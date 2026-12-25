#pragma once

#include <QAbstractListModel>
#include <QFileSystemWatcher>
#include <QTimer>
#include <QVariantMap>
#include <QVector>

// The rows on screen: a folder, the inside of an archive, search results or the trash, and which
// of them are selected.
//
// A location is a map: {kind: "folder", path}, {kind: "archive", id, inner},
// {kind: "search", path, query} or {kind: "trash"}.
class FolderModel : public QAbstractListModel
{
    Q_OBJECT
    Q_PROPERTY(int count READ count NOTIFY countChanged)
    Q_PROPERTY(bool loading READ loading NOTIFY loadingChanged)
    Q_PROPERTY(QVariantMap error READ error NOTIFY loadingChanged)
    Q_PROPERTY(int selectedCount READ selectedCount NOTIFY selectionChanged)
    Q_PROPERTY(bool hidden MEMBER m_hidden WRITE setHidden NOTIFY orderChanged)
    Q_PROPERTY(QString sort MEMBER m_sort NOTIFY orderChanged)
    Q_PROPERTY(bool descending MEMBER m_descending NOTIFY orderChanged)

public:
    explicit FolderModel(QObject *parent = nullptr);
    ~FolderModel() override;

    int rowCount(const QModelIndex &parent = {}) const override;
    QVariant data(const QModelIndex &index, int role) const override;
    QHash<int, QByteArray> roleNames() const override;

    QString path() const { return m_location.value(QStringLiteral("path")).toString(); }
    int count() const { return int(m_rows.size()); }
    bool loading() const { return m_loading; }
    QVariantMap error() const { return m_error; }
    int selectedCount() const { return m_selected; }
    // Not a property: QML would hand out a live view of it, and a question about these files would
    // follow the selection to others.
    Q_INVOKABLE QStringList selectedPaths() const;
    void setHidden(bool hidden);

    Q_INVOKABLE void open(const QVariantMap &location);
    Q_INVOKABLE void refresh();
    Q_INVOKABLE void setOrder(const QString &sort, bool descending);
    Q_INVOKABLE QVariantMap get(int row) const;
    Q_INVOKABLE int rowOf(const QString &path) const;
    // The row whose name starts with `text`, looking onwards from `from` and round the end.
    Q_INVOKABLE int find(const QString &text, int from) const;

    Q_INVOKABLE void toggle(int row);
    Q_INVOKABLE void selectOnly(int row);
    Q_INVOKABLE void selectTo(int row);
    Q_INVOKABLE void selectAll();
    Q_INVOKABLE void selectPaths(const QStringList &paths);
    Q_INVOKABLE void clearSelection();
    Q_INVOKABLE QVariantList selectedItems() const;

signals:
    void countChanged();
    void loadingChanged();
    void selectionChanged();
    void orderChanged();
    // The first rows of a new location are there (or its error is).
    void opened();

private:
    struct Row
    {
        QVariantMap item;
        QString path;
        bool selected = false;
    };

    void load(bool fresh);
    void apply(const QVariantList &items, bool fresh);
    void append(const QVariantList &items);
    void pollSearch();
    void stopSearch();
    void setSelected(int row, bool selected);
    void selectionDone();

    QVector<Row> m_rows;
    QVariantMap m_location;
    QVariantMap m_error;
    QStringList m_pending; // to be selected once they are listed
    QString m_sort = QStringLiteral("name");
    bool m_descending = false;
    bool m_hidden = false;
    bool m_loading = false;
    int m_selected = 0;
    int m_anchor = -1;
    int m_generation = 0;
    quint64 m_search = 0;
    QTimer m_searchTimer;
    QTimer m_refreshTimer;
    QFileSystemWatcher m_watcher;
};
