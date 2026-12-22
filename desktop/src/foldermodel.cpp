#include "foldermodel.h"

#include <QFutureWatcher>
#include <QSet>
#include <QThread>
#include <QtConcurrent>

#include "core.h"

namespace {

const QList<QByteArray> kRoles = {
    "path", "name", "folder", "link", "broken", "size",
    "modified", "class", "encrypted", "original", "deleted",
};
constexpr int kSelectedRole = Qt::UserRole + 100;

QString text(const QVariantMap &map, const char *key)
{
    return map.value(QLatin1String(key)).toString();
}

} // namespace

FolderModel::FolderModel(QObject *parent) : QAbstractListModel(parent)
{
    m_searchTimer.setInterval(120);
    connect(&m_searchTimer, &QTimer::timeout, this, &FolderModel::pollSearch);
    // A copy into this folder changes it many times a second.
    m_refreshTimer.setInterval(250);
    m_refreshTimer.setSingleShot(true);
    connect(&m_refreshTimer, &QTimer::timeout, this, &FolderModel::refresh);
    connect(&m_watcher, &QFileSystemWatcher::directoryChanged, this, [this] {
        if (!m_refreshTimer.isActive())
            m_refreshTimer.start();
    });
}

FolderModel::~FolderModel()
{
    stopSearch();
}

int FolderModel::rowCount(const QModelIndex &parent) const
{
    return parent.isValid() ? 0 : count();
}

QHash<int, QByteArray> FolderModel::roleNames() const
{
    // `class` and `folder` are awkward names inside a delegate, so every role gets a prefix-free
    // but unambiguous one.
    QHash<int, QByteArray> names;
    for (int i = 0; i < kRoles.size(); ++i)
        names.insert(Qt::UserRole + i, "file_" + kRoles.at(i));
    names.insert(kSelectedRole, "file_selected");
    return names;
}

QVariant FolderModel::data(const QModelIndex &index, int role) const
{
    if (!index.isValid() || index.row() >= count())
        return {};
    const Row &row = m_rows.at(index.row());
    if (role == kSelectedRole)
        return row.selected;
    const int at = role - Qt::UserRole;
    if (at < 0 || at >= kRoles.size())
        return {};
    return row.item.value(QLatin1String(kRoles.at(at)));
}

void FolderModel::setHidden(bool hidden)
{
    if (m_hidden == hidden)
        return;
    m_hidden = hidden;
    emit orderChanged();
    refresh();
}

void FolderModel::setOrder(const QString &sort, bool descending)
{
    if (m_sort == sort && m_descending == descending)
        return;
    m_sort = sort;
    m_descending = descending;
    emit orderChanged();
    if (!m_location.isEmpty())
        load(true);
}

void FolderModel::open(const QVariantMap &location)
{
    m_location = location;
    const QStringList watched = m_watcher.directories();
    if (!watched.isEmpty())
        m_watcher.removePaths(watched);
    if (text(location, "kind") == QLatin1String("folder"))
        m_watcher.addPath(text(location, "path"));
    load(true);
}

void FolderModel::refresh()
{
    if (!m_location.isEmpty() && text(m_location, "kind") != QLatin1String("search"))
        load(false);
}

void FolderModel::load(bool fresh)
{
    const int generation = ++m_generation;
    stopSearch();
    const QString kind = text(m_location, "kind");
    if (fresh) {
        m_anchor = -1;
        m_loading = true;
        emit loadingChanged();
    }

    if (kind == QLatin1String("search")) {
        apply({}, true);
        m_error.clear();
        m_search = core::start({
            { QStringLiteral("op"), QStringLiteral("search") },
            { QStringLiteral("folder"), m_location.value(QStringLiteral("path")) },
            { QStringLiteral("query"), m_location.value(QStringLiteral("query")) },
            { QStringLiteral("hidden"), m_hidden },
            { QStringLiteral("limit"), 2000 },
        });
        m_searchTimer.start();
        return;
    }

    QVariantMap request {
        { QStringLiteral("hidden"), m_hidden },
        { QStringLiteral("sort"), m_sort },
        { QStringLiteral("descending"), m_descending },
    };
    if (kind == QLatin1String("archive")) {
        request.insert(QStringLiteral("op"), QStringLiteral("archive_list"));
        request.insert(QStringLiteral("id"), m_location.value(QStringLiteral("id")));
        request.insert(QStringLiteral("folder"), m_location.value(QStringLiteral("inner")));
    } else if (kind == QLatin1String("trash")) {
        request.insert(QStringLiteral("op"), QStringLiteral("trash_list"));
        request.insert(QStringLiteral("volumes"), m_location.value(QStringLiteral("volumes")));
    } else {
        request.insert(QStringLiteral("op"), QStringLiteral("list"));
        request.insert(QStringLiteral("path"), m_location.value(QStringLiteral("path")));
    }

    auto *watcher = new QFutureWatcher<QVariantMap>(this);
    connect(watcher, &QFutureWatcher<QVariantMap>::finished, this, [this, watcher, generation, fresh] {
        watcher->deleteLater();
        if (generation != m_generation)
            return; // somewhere else by now
        const QVariantMap answer = watcher->result();
        m_error = answer.value(QStringLiteral("error")).toMap();
        apply(answer.value(QStringLiteral("ok")).toMap().value(QStringLiteral("items")).toList(),
              fresh || !m_error.isEmpty());
        m_loading = false;
        emit loadingChanged();
        if (fresh)
            emit opened();
    });
    watcher->setFuture(QtConcurrent::run([request] { return core::call(request); }));
}

void FolderModel::apply(const QVariantList &items, bool fresh)
{
    QVector<Row> next;
    next.reserve(items.size());
    QSet<QString> kept;
    if (!fresh) {
        for (const Row &row : std::as_const(m_rows)) {
            if (row.selected)
                kept.insert(row.path);
        }
    }
    for (const QString &path : std::as_const(m_pending))
        kept.insert(path);
    int selected = 0;
    for (const QVariant &item : items) {
        Row row;
        row.item = item.toMap();
        row.path = text(row.item, "path");
        row.selected = kept.contains(row.path);
        selected += row.selected;
        next.append(row);
    }
    if (selected > 0)
        m_pending.clear();

    const int before = count();
    if (fresh) {
        beginResetModel();
        m_rows = next;
        endResetModel();
    } else {
        // Keep the place on screen: take out what is gone, put in what is new, and only start over
        // when what stayed is in another order.
        QSet<QString> there;
        for (const Row &row : std::as_const(next))
            there.insert(row.path);
        for (int i = count() - 1; i >= 0; --i) {
            if (!there.contains(m_rows.at(i).path)) {
                beginRemoveRows({}, i, i);
                m_rows.removeAt(i);
                endRemoveRows();
            }
        }
        QSet<QString> have;
        for (const Row &row : std::as_const(m_rows))
            have.insert(row.path);
        bool sameOrder = true;
        for (int i = 0; i < next.size(); ++i) {
            if (!have.contains(next.at(i).path)) {
                beginInsertRows({}, i, i);
                m_rows.insert(i, next.at(i));
                endInsertRows();
            } else if (i >= m_rows.size() || m_rows.at(i).path != next.at(i).path) {
                sameOrder = false;
                break;
            } else if (m_rows.at(i).item != next.at(i).item
                       || m_rows.at(i).selected != next.at(i).selected) {
                m_rows[i] = next.at(i);
                emit dataChanged(index(i), index(i));
            }
        }
        if (!sameOrder) {
            beginResetModel();
            m_rows = next;
            endResetModel();
        }
    }
    if (count() != before)
        emit countChanged();
    if (m_anchor >= count())
        m_anchor = -1;
    selectionDone();
}

void FolderModel::append(const QVariantList &items)
{
    if (items.isEmpty())
        return;
    beginInsertRows({}, count(), count() + int(items.size()) - 1);
    for (const QVariant &item : items) {
        Row row;
        row.item = item.toMap();
        row.path = text(row.item, "path");
        m_rows.append(row);
    }
    endInsertRows();
    emit countChanged();
}

void FolderModel::pollSearch()
{
    const QVariantMap answer = core::poll(m_search).value(QStringLiteral("ok")).toMap();
    append(answer.value(QStringLiteral("found")).toList());
    if (answer.isEmpty() || answer.value(QStringLiteral("done")).toBool()) {
        m_searchTimer.stop();
        m_search = 0;
        m_error = answer.value(QStringLiteral("error")).toMap();
        m_loading = false;
        emit loadingChanged();
        emit opened();
    }
}

void FolderModel::stopSearch()
{
    if (m_search == 0)
        return;
    m_searchTimer.stop();
    // Nobody will ask for its answer again; let it end and be forgotten.
    const quint64 job = m_search;
    m_search = 0;
    core::cancel(job);
    (void)QtConcurrent::run([job] {
        for (int i = 0; i < 500; ++i) {
            const QVariantMap answer = core::poll(job).value(QStringLiteral("ok")).toMap();
            if (answer.isEmpty() || answer.value(QStringLiteral("done")).toBool())
                return;
            QThread::msleep(20);
        }
    });
}

QVariantMap FolderModel::get(int row) const
{
    return row >= 0 && row < count() ? m_rows.at(row).item : QVariantMap();
}

int FolderModel::rowOf(const QString &path) const
{
    for (int i = 0; i < count(); ++i) {
        if (m_rows.at(i).path == path)
            return i;
    }
    return -1;
}

int FolderModel::find(const QString &start, int from) const
{
    for (int i = 0; i < count(); ++i) {
        const int row = (qMax(from, 0) + i) % count();
        if (text(m_rows.at(row).item, "name").startsWith(start, Qt::CaseInsensitive))
            return row;
    }
    return -1;
}

void FolderModel::setSelected(int row, bool selected)
{
    if (row < 0 || row >= count() || m_rows.at(row).selected == selected)
        return;
    m_rows[row].selected = selected;
    emit dataChanged(index(row), index(row), { kSelectedRole });
}

void FolderModel::selectionDone()
{
    m_selected = 0;
    for (const Row &row : std::as_const(m_rows))
        m_selected += row.selected;
    emit selectionChanged();
}

void FolderModel::toggle(int row)
{
    if (row < 0 || row >= count())
        return;
    setSelected(row, !m_rows.at(row).selected);
    m_anchor = row;
    selectionDone();
}

void FolderModel::selectOnly(int row)
{
    for (int i = 0; i < count(); ++i)
        setSelected(i, i == row);
    m_anchor = row;
    selectionDone();
}

void FolderModel::selectTo(int row)
{
    const int from = m_anchor < 0 ? row : m_anchor;
    for (int i = 0; i < count(); ++i)
        setSelected(i, i >= qMin(from, row) && i <= qMax(from, row));
    m_anchor = from;
    selectionDone();
}

void FolderModel::selectAll()
{
    for (int i = 0; i < count(); ++i)
        setSelected(i, true);
    selectionDone();
}

void FolderModel::selectPaths(const QStringList &paths)
{
    m_pending = paths;
    int found = 0;
    for (int i = 0; i < count(); ++i) {
        const bool wanted = paths.contains(m_rows.at(i).path);
        found += wanted;
        setSelected(i, wanted);
    }
    if (found > 0)
        m_pending.clear();
    selectionDone();
}

void FolderModel::clearSelection()
{
    m_pending.clear();
    if (m_selected == 0)
        return;
    for (int i = 0; i < count(); ++i)
        setSelected(i, false);
    selectionDone();
}

QStringList FolderModel::selectedPaths() const
{
    QStringList paths;
    for (const Row &row : m_rows) {
        if (row.selected)
            paths.append(row.path);
    }
    return paths;
}

QVariantList FolderModel::selectedItems() const
{
    QVariantList items;
    for (const Row &row : m_rows) {
        if (row.selected)
            items.append(row.item);
    }
    return items;
}
