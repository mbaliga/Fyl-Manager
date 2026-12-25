#include "shell.h"

#include <QDir>
#include <QFileInfo>
#include <QGuiApplication>
#include <QQmlContext>
#include <QUrl>

#include "app.h"
#include "core.h"
#include "foldermodel.h"
#include "glyph.h"
#include "jobs.h"
#include "thumbnails.h"

void Shell::prepare()
{
#if QT_VERSION < QT_VERSION_CHECK(6, 0, 0)
    QGuiApplication::setAttribute(Qt::AA_EnableHighDpiScaling);
    QGuiApplication::setAttribute(Qt::AA_UseHighDpiPixmaps);
#endif
    QCoreApplication::setApplicationName(QStringLiteral("fylz.mbaliga"));
    QCoreApplication::setApplicationVersion(QStringLiteral(FYLZ_VERSION));
    QGuiApplication::setApplicationDisplayName(QStringLiteral("Fylz"));
    QGuiApplication::setDesktopFileName(QStringLiteral("io.github.mbaliga.Fylz"));
}

Shell::Shell()
    : m_app(std::make_unique<App>())
    , m_jobs(std::make_unique<Jobs>())
    , m_folder(std::make_unique<FolderModel>())
{
    core::installTrash();
    qmlRegisterType<Glyph>("Fylz", 1, 0, "Glyph");

    m_folder->setHidden(m_app->setting(QStringLiteral("hidden"), false).toBool());
    m_folder->setOrder(m_app->setting(QStringLiteral("sort"), QStringLiteral("name")).toString(),
                       m_app->setting(QStringLiteral("descending"), false).toBool());

    m_engine = std::make_unique<QQmlApplicationEngine>();
    m_engine->addImageProvider(QStringLiteral("thumbnail"), new Thumbnails(Thumbnails::Picture));
    m_engine->addImageProvider(QStringLiteral("pdf"), new Thumbnails(Thumbnails::PdfPage));
    // `App::call` finds its engine through this ownership.
    QQmlEngine::setContextForObject(m_app.get(), m_engine->rootContext());
    m_engine->rootContext()->setContextProperty(QStringLiteral("fylz"), m_app.get());
    m_engine->rootContext()->setContextProperty(QStringLiteral("jobs"), m_jobs.get());
    m_engine->rootContext()->setContextProperty(QStringLiteral("rows"), m_folder.get());
}

Shell::~Shell()
{
    m_engine.reset(); // before what its bindings read
}

bool Shell::open(const QString &path)
{
    QString start = path;
    if (start.startsWith(QLatin1String("file:")))
        start = QUrl(start).toLocalFile();
    if (!start.isEmpty())
        start = QFileInfo(start).absoluteFilePath();
    m_engine->setInitialProperties({ { QStringLiteral("start"), start } });
    m_engine->load(QUrl(QStringLiteral("qrc:/qml/Main.qml")));
    return !m_engine->rootObjects().isEmpty();
}
