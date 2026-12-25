#pragma once

#include <QList>
#include <QObject>
#include <QTimer>
#include <QVariantList>

// Copies, archives and everything else that takes time. QML starts them and hears when they end.
class Jobs : public QObject
{
    Q_OBJECT
    // The running jobs that have been running long enough to show.
    Q_PROPERTY(QVariantList active READ active NOTIFY changed)
    Q_PROPERTY(bool busy READ busy NOTIFY changed)

public:
    explicit Jobs(QObject *parent = nullptr);
    ~Jobs() override;

    QVariantList active() const;
    bool busy() const { return !m_jobs.isEmpty(); }

    Q_INVOKABLE quint64 start(const QVariantMap &request);
    Q_INVOKABLE void cancel(quint64 id);

signals:
    void changed();
    // Either `result` or `error` is filled.
    void finished(quint64 id, const QVariantMap &request, const QVariantMap &result,
                  const QVariantMap &error);

private:
    struct Job
    {
        quint64 id;
        QVariantMap request;
        QVariantMap progress;
        int ticks = 0;
        bool stopping = false;
    };

    void tick();

    QList<Job> m_jobs;
    QTimer m_timer;
};
