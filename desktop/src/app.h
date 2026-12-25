#pragma once

#include <QJSValue>
#include <QObject>
#include <QSettings>
#include <QTemporaryDir>
#include <QVariantList>

#include <memory>

// What the interface needs from the system: places, the clipboard, opening files elsewhere,
// numbers and dates as people write them, and remembered choices.
class App : public QObject
{
    Q_OBJECT
    // "ubuntu-touch", "linux", "windows" or "macos"
    Q_PROPERTY(QString platform READ platform CONSTANT)
    Q_PROPERTY(QString version READ version CONSTANT)
    Q_PROPERTY(QString home READ home CONSTANT)
    // Whether the trash can be looked into from here; otherwise the system shows its own.
    Q_PROPERTY(bool hasTrashView READ hasTrashView CONSTANT)
    Q_PROPERTY(bool hasPdf READ hasPdf CONSTANT)
    Q_PROPERTY(int qtMajor READ qtMajor CONSTANT)
    Q_PROPERTY(qreal scale READ scale CONSTANT)
    Q_PROPERTY(bool systemDark READ systemDark NOTIFY systemDarkChanged)
    Q_PROPERTY(QVariantList places READ places NOTIFY placesChanged)
    Q_PROPERTY(QVariantMap clipboard READ clipboard NOTIFY clipboardChanged)

public:
    explicit App(QObject *parent = nullptr);

    QString platform() const;
    QString version() const { return QStringLiteral(FYLZ_VERSION); }
    QString home() const;
    bool hasTrashView() const;
    bool hasPdf() const;
    int qtMajor() const { return QT_VERSION_MAJOR; }
    qreal scale() const;
    bool systemDark() const { return m_dark; }
    QVariantList places() const { return m_places; }
    QVariantMap clipboard() const;

    // Runs a short request off the UI thread and hands its answer to `done`.
    Q_INVOKABLE void call(const QVariantMap &request, const QJSValue &done);

    Q_INVOKABLE void copy(const QStringList &paths, bool cut);
    Q_INVOKABLE void clearClipboard();
    Q_INVOKABLE void copyText(const QString &text);

    Q_INVOKABLE bool openWithSystem(const QString &path);
    Q_INVOKABLE void openSystemTrash();

    Q_INVOKABLE QStringList trashVolumes() const;
    Q_INVOKABLE double freeSpace(const QString &path) const;
    Q_INVOKABLE double totalSpace(const QString &path) const;
    // A private folder for looking at one thing out of an archive; gone when the app closes.
    Q_INVOKABLE QString previewFolder();

    Q_INVOKABLE QString size(double bytes) const;
    Q_INVOKABLE QString date(double seconds) const;
    Q_INVOKABLE QString longDate(double seconds) const;

    Q_INVOKABLE QString parentOf(const QString &path) const;
    Q_INVOKABLE QString nameOf(const QString &path) const;
    // [{name, path}] from the closest place down to `path`.
    Q_INVOKABLE QVariantList crumbs(const QString &path) const;
    Q_INVOKABLE QString tidy(const QString &path) const;
    // Paths out of dropped or pasted file: addresses.
    Q_INVOKABLE QStringList pathsOf(const QVariantList &urls) const;
    Q_INVOKABLE QString urlOf(const QString &path) const;
    Q_INVOKABLE QString thumbnail(const QString &path, double modified) const;
    Q_INVOKABLE QString pdfPage(const QString &path, int page) const;
    Q_INVOKABLE int pdfPages(const QString &path) const;

    Q_INVOKABLE QVariant setting(const QString &key, const QVariant &otherwise) const;
    Q_INVOKABLE void setSetting(const QString &key, const QVariant &value);

    void updateDark();

protected:
    // macOS hands over files as events, not as arguments.
    bool eventFilter(QObject *watched, QEvent *event) override;

signals:
    void openRequested(const QString &path);
    void systemDarkChanged();
    void placesChanged();
    void clipboardChanged();

private:
    void updatePlaces();

    QVariantList m_places;
    QSettings m_settings;
    std::unique_ptr<QTemporaryDir> m_previews;
    bool m_dark = false;
};
