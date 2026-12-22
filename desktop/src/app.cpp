#include "app.h"

#include <QClipboard>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFileInfo>
#include <QFileOpenEvent>
#include <QFutureWatcher>
#include <QGuiApplication>
#include <QLocale>
#include <QMimeData>
#include <QPalette>
#include <QProcess>
#include <QStandardPaths>
#include <QStorageInfo>
#include <QStyleHints>
#include <QTimer>
#include <QUrl>
#include <QtConcurrent>
#include <QtQml/QQmlContext>
#include <QtQml/QQmlEngine>

#ifdef FYLZ_HAS_PDF
#include <QPdfDocument>
#endif

#include "core.h"

namespace {

// File managers on Linux tell a cut from a copy with these.
const QString kGnomeCopied = QStringLiteral("x-special/gnome-copied-files");
const QString kKdeCut = QStringLiteral("application/x-kde-cutselection");
const QString kWindowsEffect = QStringLiteral("Preferred DropEffect");

QString clean(const QString &path)
{
    return QDir::cleanPath(QDir::fromNativeSeparators(path));
}

bool isUserVolume(const QStorageInfo &volume)
{
    if (!volume.isValid() || !volume.isReady() || volume.bytesTotal() <= 0)
        return false;
#ifdef Q_OS_WIN
    return true;
#else
    const QString root = volume.rootPath();
#ifdef Q_OS_MACOS
    return root.startsWith(QLatin1String("/Volumes/"));
#else
    for (const char *base : { "/media/", "/run/media/", "/mnt/" }) {
        if (root.startsWith(QLatin1String(base)))
            return true;
    }
    return false;
#endif
#endif
}

} // namespace

App::App(QObject *parent)
    : QObject(parent)
    , m_settings(QSettings::IniFormat, QSettings::UserScope, QStringLiteral("fylz.mbaliga"),
                 QStringLiteral("fylz.mbaliga"))
{
    updateDark();
    updatePlaces();
    QCoreApplication::instance()->installEventFilter(this);
    connect(QGuiApplication::clipboard(), &QClipboard::dataChanged, this, &App::clipboardChanged);
    // A stick is plugged in rarely enough, and asking is cheap enough, to simply look.
    auto *look = new QTimer(this);
    look->setInterval(4000);
    connect(look, &QTimer::timeout, this, &App::updatePlaces);
    look->start();
#if QT_VERSION >= QT_VERSION_CHECK(6, 5, 0)
    connect(QGuiApplication::styleHints(), &QStyleHints::colorSchemeChanged, this,
            &App::updateDark);
#endif
}

bool App::eventFilter(QObject *watched, QEvent *event)
{
    if (event->type() == QEvent::FileOpen) {
        const QString path = static_cast<QFileOpenEvent *>(event)->file();
        if (!path.isEmpty()) {
            emit openRequested(clean(path));
            return true;
        }
    }
    return QObject::eventFilter(watched, event);
}

QString App::platform() const
{
#if defined(Q_OS_WIN)
    return QStringLiteral("windows");
#elif defined(Q_OS_MACOS)
    return QStringLiteral("macos");
#else
    // Lomiri, the shell of Ubuntu Touch, gives every app its grid unit.
    static const bool touch = qEnvironmentVariableIsSet("GRID_UNIT_PX");
    return touch ? QStringLiteral("ubuntu-touch") : QStringLiteral("linux");
#endif
}

QString App::home() const
{
    // The window test's own: Windows asks the account, not the environment, where home is.
    static const QString given = qEnvironmentVariable("FYLZ_HOME");
    return clean(given.isEmpty() ? QDir::homePath() : given);
}

bool App::hasTrashView() const
{
#if defined(Q_OS_WIN) || defined(Q_OS_MACOS)
    return false;
#else
    return true;
#endif
}

bool App::hasPdf() const
{
#ifdef FYLZ_HAS_PDF
    return true;
#else
    return false;
#endif
}

qreal App::scale() const
{
    // Ubuntu Touch gives the size of a grid unit in pixels, 8 on an ordinary desktop screen.
    bool ok = false;
    const double unit = qEnvironmentVariable("GRID_UNIT_PX").toDouble(&ok);
    if (ok && unit > 0)
        return unit / 8.0 / qGuiApp->devicePixelRatio();
    return 1.0;
}

void App::updateDark()
{
    bool dark = false;
#if QT_VERSION >= QT_VERSION_CHECK(6, 5, 0)
    dark = QGuiApplication::styleHints()->colorScheme() == Qt::ColorScheme::Dark;
#else
    const QPalette palette = QGuiApplication::palette();
    dark = palette.color(QPalette::Window).lightness() < palette.color(QPalette::WindowText).lightness();
#endif
    if (platform() == QLatin1String("ubuntu-touch")) {
        const QString config = QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation);
        for (const char *toolkit : { "/lomiri-ui-toolkit/theme.ini", "/ubuntu-ui-toolkit/theme.ini" }) {
            QFile file(config + QLatin1String(toolkit));
            if (file.open(QIODevice::ReadOnly))
                dark = file.read(4096).contains("SuruDark");
        }
    }
    if (dark != m_dark) {
        m_dark = dark;
        emit systemDarkChanged();
    }
}

void App::updatePlaces()
{
    QVariantList places;
    const auto add = [&places](const QString &name, const QString &path, const QString &icon) {
        places.append(QVariantMap { { QStringLiteral("name"), name },
                                    { QStringLiteral("path"), clean(path) },
                                    { QStringLiteral("icon"), icon } });
    };
    add(tr("Home"), home(), QStringLiteral("home"));
    const struct
    {
        QStandardPaths::StandardLocation location;
        QString name;
        const char *icon;
    } standard[] = {
        { QStandardPaths::DesktopLocation, tr("Desktop"), "desktop" },
        { QStandardPaths::DocumentsLocation, tr("Documents"), "document" },
        { QStandardPaths::DownloadLocation, tr("Downloads"), "download" },
        { QStandardPaths::PicturesLocation, tr("Pictures"), "image" },
        { QStandardPaths::MusicLocation, tr("Music"), "audio" },
        { QStandardPaths::MoviesLocation, tr("Videos"), "video" },
    };
    for (const auto &place : standard) {
        const QString path = QStandardPaths::writableLocation(place.location);
        // A folder that was never set up answers with the home folder.
        if (!path.isEmpty() && clean(path) != home() && QFileInfo(path).isDir())
            add(place.name, path, QLatin1String(place.icon));
    }
    const QList<QStorageInfo> volumes = QStorageInfo::mountedVolumes();
    for (const QStorageInfo &volume : volumes) {
        if (!isUserVolume(volume))
            continue;
        QString name = volume.name().isEmpty() ? QFileInfo(volume.rootPath()).fileName()
                                               : volume.name();
#ifdef Q_OS_WIN
        const QString letter = volume.rootPath().left(2);
        name = name.isEmpty() ? letter : name + QStringLiteral(" (") + letter + QLatin1Char(')');
#endif
        add(name, volume.rootPath(), QStringLiteral("drive"));
    }
    if (places != m_places) {
        m_places = places;
        emit placesChanged();
    }
}

void App::call(const QVariantMap &request, const QJSValue &done)
{
    auto *watcher = new QFutureWatcher<QVariantMap>(this);
    connect(watcher, &QFutureWatcher<QVariantMap>::finished, this, [this, watcher, done] {
        watcher->deleteLater();
        if (!done.isCallable())
            return;
        QQmlEngine *engine = qmlEngine(this);
        if (engine == nullptr)
            return;
        QJSValue callback = done;
        const QJSValue result = callback.call({ engine->toScriptValue(watcher->result()) });
        if (result.isError())
            qWarning("%s", qPrintable(result.toString()));
    });
    watcher->setFuture(QtConcurrent::run([request] { return core::call(request); }));
}

QVariantMap App::clipboard() const
{
    const QMimeData *data = QGuiApplication::clipboard()->mimeData();
    if (data == nullptr || !data->hasUrls())
        return {};
    QStringList paths;
    const QList<QUrl> urls = data->urls();
    for (const QUrl &url : urls) {
        if (url.isLocalFile())
            paths.append(clean(url.toLocalFile()));
    }
    if (paths.isEmpty())
        return {};
    const bool cut = data->data(kGnomeCopied).startsWith("cut")
        || data->data(kKdeCut).startsWith('1')
        || data->data(kWindowsEffect).startsWith('\x02');
    return { { QStringLiteral("paths"), paths }, { QStringLiteral("cut"), cut } };
}

void App::copy(const QStringList &paths, bool cut)
{
    QList<QUrl> urls;
    QByteArray gnome = cut ? "cut" : "copy";
    for (const QString &path : paths) {
        const QUrl url = QUrl::fromLocalFile(path);
        urls.append(url);
        gnome += '\n' + url.toEncoded();
    }
    auto *data = new QMimeData;
    data->setUrls(urls);
    data->setData(kGnomeCopied, gnome);
    data->setData(kKdeCut, cut ? "1" : "0");
    data->setData(kWindowsEffect, QByteArray(cut ? "\x02\0\0\0" : "\x05\0\0\0", 4));
    QGuiApplication::clipboard()->setMimeData(data);
}

void App::clearClipboard()
{
    QGuiApplication::clipboard()->clear();
}

void App::copyText(const QString &text)
{
    QGuiApplication::clipboard()->setText(text);
}

bool App::openWithSystem(const QString &path)
{
    return QDesktopServices::openUrl(QUrl::fromLocalFile(path));
}

void App::openSystemTrash()
{
#if defined(Q_OS_WIN)
    QProcess::startDetached(QStringLiteral("explorer.exe"), { QStringLiteral("shell:RecycleBinFolder") });
#elif defined(Q_OS_MACOS)
    QProcess::startDetached(QStringLiteral("open"), { home() + QStringLiteral("/.Trash") });
#endif
}

QStringList App::trashVolumes() const
{
    QStringList roots;
    const QList<QStorageInfo> volumes = QStorageInfo::mountedVolumes();
    for (const QStorageInfo &volume : volumes) {
        if (volume.isValid() && volume.isReady() && !volume.isReadOnly() && volume.bytesTotal() > 0)
            roots.append(volume.rootPath());
    }
    return roots;
}

double App::freeSpace(const QString &path) const
{
    return double(QStorageInfo(path).bytesAvailable());
}

double App::totalSpace(const QString &path) const
{
    return double(QStorageInfo(path).bytesTotal());
}

QString App::previewFolder()
{
    if (!m_previews)
        m_previews = std::make_unique<QTemporaryDir>();
    // One folder for each look, so that two files of one name do not meet.
    static int count = 0;
    const QString folder = m_previews->path() + QLatin1Char('/') + QString::number(++count);
    return m_previews->isValid() && QDir().mkpath(folder) ? folder : QString();
}

QString App::size(double bytes) const
{
    return QLocale().formattedDataSize(qint64(bytes), bytes < 1024 ? 0 : 1,
                                       QLocale::DataSizeTraditionalFormat);
}

// Without the seconds that some locales put into their short form.
static QString clock(const QLocale &locale, const QTime &time)
{
    return locale.toString(time, locale.timeFormat(QLocale::ShortFormat).remove(QLatin1String(":ss")));
}

QString App::date(double seconds) const
{
    if (seconds <= 0)
        return {};
    const QDateTime when = QDateTime::fromSecsSinceEpoch(qint64(seconds));
    const QDate today = QDate::currentDate();
    const QLocale locale;
    if (when.date() == today)
        return clock(locale, when.time());
    if (when.date() == today.addDays(-1))
        return tr("Yesterday");
    if (when.date().year() == today.year())
        return locale.toString(when.date(), QStringLiteral("d MMM"));
    return locale.toString(when.date(), QStringLiteral("d MMM yyyy"));
}

QString App::longDate(double seconds) const
{
    if (seconds <= 0)
        return {};
    const QDateTime when = QDateTime::fromSecsSinceEpoch(qint64(seconds));
    const QLocale locale;
    return locale.toString(when.date(), QStringLiteral("d MMMM yyyy")) + QStringLiteral(", ")
        + clock(locale, when.time());
}

QString App::parentOf(const QString &path) const
{
    const QString cleaned = clean(path);
    const QDir dir(cleaned);
    if (dir.isRoot())
        return cleaned;
    const int slash = cleaned.lastIndexOf(QLatin1Char('/'));
    if (slash < 0)
        return cleaned;
    const QString parent = cleaned.left(slash);
    // "/" and "C:/" keep their slash.
    return parent.isEmpty() || parent.endsWith(QLatin1Char(':')) ? parent + QLatin1Char('/') : parent;
}

QString App::nameOf(const QString &path) const
{
    const QString cleaned = clean(path);
    for (const QVariant &place : m_places) {
        const QVariantMap map = place.toMap();
        if (map.value(QStringLiteral("path")).toString() == cleaned)
            return map.value(QStringLiteral("name")).toString();
    }
    const QString name = cleaned.mid(cleaned.lastIndexOf(QLatin1Char('/')) + 1);
    return name.isEmpty() ? (cleaned == QLatin1String("/") ? tr("Computer") : cleaned) : name;
}

QVariantList App::crumbs(const QString &path) const
{
    QVariantList list;
    QString at = clean(path);
    for (;;) {
        list.prepend(QVariantMap { { QStringLiteral("name"), nameOf(at) },
                                   { QStringLiteral("path"), at } });
        const QString parent = parentOf(at);
        if (parent == at || at == home())
            break;
        at = parent;
    }
    return list;
}

QString App::tidy(const QString &path) const
{
    const QString cleaned = clean(path);
    const QString base = home();
    if (cleaned == base)
        return QStringLiteral("~");
    if (cleaned.startsWith(base + QLatin1Char('/')))
        return QLatin1Char('~') + cleaned.mid(base.size());
    return QDir::toNativeSeparators(cleaned);
}

QStringList App::pathsOf(const QVariantList &urls) const
{
    QStringList paths;
    for (const QVariant &value : urls) {
        const QUrl url = value.toUrl();
        if (url.isLocalFile())
            paths.append(clean(url.toLocalFile()));
    }
    return paths;
}

QString App::urlOf(const QString &path) const
{
    return QUrl::fromLocalFile(path).toString(QUrl::FullyEncoded);
}

QString App::thumbnail(const QString &path, double modified) const
{
    // The time makes a changed picture a new address.
    return QStringLiteral("image://thumbnail/")
        + QString::fromLatin1(path.toUtf8().toBase64(QByteArray::Base64UrlEncoding))
        + QLatin1Char('/') + QString::number(qint64(modified));
}

QString App::pdfPage(const QString &path, int page) const
{
    return QStringLiteral("image://pdf/")
        + QString::fromLatin1(path.toUtf8().toBase64(QByteArray::Base64UrlEncoding))
        + QLatin1Char('/') + QString::number(page);
}

int App::pdfPages(const QString &path) const
{
#ifdef FYLZ_HAS_PDF
    QPdfDocument document;
    document.load(path);
    return document.pageCount();
#else
    Q_UNUSED(path)
    return 0;
#endif
}

QVariant App::setting(const QString &key, const QVariant &otherwise) const
{
    const QVariant value = m_settings.value(key);
    if (!value.isValid())
        return otherwise;
    // An INI file knows only text.
    if (otherwise.userType() == QMetaType::Bool)
        return value.toBool();
    return value;
}

void App::setSetting(const QString &key, const QVariant &value)
{
    m_settings.setValue(key, value);
}
