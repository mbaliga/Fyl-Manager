#include "jobs.h"

#include <QThread>

#include "core.h"

namespace {
constexpr int kInterval = 60;
constexpr int kQuietTicks = 5; // a third of a second: shorter work ends without a flash
} // namespace

Jobs::Jobs(QObject *parent) : QObject(parent)
{
    m_timer.setInterval(kInterval);
    connect(&m_timer, &QTimer::timeout, this, &Jobs::tick);
}

Jobs::~Jobs()
{
    // Leaving in the middle of a copy: stop it and let it remove its unfinished part.
    for (const Job &job : std::as_const(m_jobs))
        core::cancel(job.id);
    for (const Job &job : std::as_const(m_jobs)) {
        for (int i = 0; i < 100; ++i) {
            const QVariantMap answer = core::poll(job.id);
            if (!answer.contains(QStringLiteral("ok"))
                || answer.value(QStringLiteral("ok")).toMap().value(QStringLiteral("done")).toBool())
                break;
            QThread::msleep(20);
        }
    }
}

QVariantList Jobs::active() const
{
    QVariantList list;
    for (const Job &job : m_jobs) {
        if (job.ticks < kQuietTicks)
            continue;
        const double total = job.progress.value(QStringLiteral("of_bytes")).toDouble();
        const double items = job.progress.value(QStringLiteral("of_items")).toDouble();
        double fraction = -1;
        if (total > 0)
            fraction = job.progress.value(QStringLiteral("bytes")).toDouble() / total;
        else if (items > 0)
            fraction = job.progress.value(QStringLiteral("items")).toDouble() / items;
        list.append(QVariantMap {
            { QStringLiteral("id"), job.id },
            { QStringLiteral("op"), job.request.value(QStringLiteral("op")) },
            { QStringLiteral("mode"), job.request.value(QStringLiteral("mode")) },
            { QStringLiteral("current"), job.progress.value(QStringLiteral("current")) },
            { QStringLiteral("fraction"), qMin(fraction, 1.0) },
            { QStringLiteral("stopping"), job.stopping },
        });
    }
    return list;
}

quint64 Jobs::start(const QVariantMap &request)
{
    Job job;
    job.id = core::start(request);
    job.request = request;
    m_jobs.append(job);
    m_timer.start();
    emit changed();
    return job.id;
}

void Jobs::cancel(quint64 id)
{
    for (Job &job : m_jobs) {
        if (job.id == id)
            job.stopping = true;
    }
    core::cancel(id);
    emit changed();
}

void Jobs::tick()
{
    QList<QPair<Job, QVariantMap>> done;
    for (int i = 0; i < m_jobs.size();) {
        Job &job = m_jobs[i];
        const QVariantMap answer = core::poll(job.id).value(QStringLiteral("ok")).toMap();
        ++job.ticks;
        if (answer.isEmpty() || answer.value(QStringLiteral("done")).toBool()) {
            done.append({ job, answer });
            m_jobs.removeAt(i);
            continue;
        }
        job.progress = answer.value(QStringLiteral("progress")).toMap();
        ++i;
    }
    if (m_jobs.isEmpty())
        m_timer.stop();
    emit changed();
    for (const auto &[job, answer] : std::as_const(done)) {
        QVariantMap request = job.request;
        request.remove(QStringLiteral("password"));
        emit finished(job.id, request, answer.value(QStringLiteral("result")).toMap(),
                      answer.value(QStringLiteral("error")).toMap());
    }
}
