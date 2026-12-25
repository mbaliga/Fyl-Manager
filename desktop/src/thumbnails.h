#pragma once

#include <QQuickAsyncImageProvider>
#include <QThreadPool>

// image://thumbnail/<path>/<time> and image://pdf/<path>/<page>, read off the UI thread.
class Thumbnails : public QQuickAsyncImageProvider
{
public:
    enum Kind { Picture, PdfPage };
    explicit Thumbnails(Kind kind);
    ~Thumbnails() override;

    QQuickImageResponse *requestImageResponse(const QString &id, const QSize &wanted) override;

private:
    Kind m_kind;
    QThreadPool m_pool;
};
