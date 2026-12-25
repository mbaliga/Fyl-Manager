#include "core.h"

#include <QFile>
#include <QJsonDocument>
#include <QJsonObject>

#include <algorithm>
#include <cstring>

#include "fylz.h"

namespace {

QByteArray encode(const QVariantMap &request)
{
    return QJsonDocument(QJsonObject::fromVariantMap(request)).toJson(QJsonDocument::Compact);
}

QVariantMap decode(char *answer)
{
    const QVariantMap map = QJsonDocument::fromJson(answer).object().toVariantMap();
    fylz_free(answer);
    return map;
}

#if defined(Q_OS_WIN) || defined(Q_OS_MACOS)
extern "C" int32_t systemTrash(const char *path, char *message, size_t capacity)
{
    QFile file(QString::fromUtf8(path));
    if (file.moveToTrash())
        return 0;
    const QByteArray reason = file.errorString().toUtf8();
    const size_t length = std::min(capacity - 1, size_t(reason.size()));
    std::memcpy(message, reason.constData(), length);
    message[length] = '\0';
    return 1;
}
#endif

} // namespace

QVariantMap core::call(const QVariantMap &request)
{
    return decode(fylz_call(encode(request).constData()));
}

quint64 core::start(const QVariantMap &request)
{
    return fylz_start(encode(request).constData());
}

QVariantMap core::poll(quint64 job)
{
    return decode(fylz_poll(job));
}

void core::cancel(quint64 job)
{
    fylz_cancel(job);
}

void core::installTrash()
{
#if defined(Q_OS_WIN) || defined(Q_OS_MACOS)
    fylz_set_trash_hook(systemTrash);
#endif
}
