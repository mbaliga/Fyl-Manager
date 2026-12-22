#include "thumbnails.h"

#include <QImageReader>
#include <QPainter>
#include <QRunnable>
#include <QThread>

#include <atomic>

#ifdef FYLZ_HAS_PDF
#include <QPdfDocument>
#endif

namespace {

class Response : public QQuickImageResponse, public QRunnable
{
public:
    Response(Thumbnails::Kind kind, const QString &id, const QSize &wanted)
        : m_kind(kind), m_wanted(wanted)
    {
        setAutoDelete(false); // the engine deletes a response when it is done with it
        const int slash = id.lastIndexOf(QLatin1Char('/'));
        m_path = QString::fromUtf8(QByteArray::fromBase64(id.left(slash).toLatin1(),
                                                          QByteArray::Base64UrlEncoding));
        m_page = id.mid(slash + 1).toInt();
    }

    void run() override
    {
        if (!m_cancelled) {
            if (m_kind == Thumbnails::PdfPage)
                readPage();
            else
                readPicture();
        }
        emit finished();
    }

    QQuickTextureFactory *textureFactory() const override
    {
        return QQuickTextureFactory::textureFactoryForImage(m_image);
    }

    QString errorString() const override
    {
        return m_image.isNull() ? QStringLiteral("no picture") : QString();
    }

    void cancel() override { m_cancelled = true; }

private:
    void readPicture()
    {
        QImageReader reader(m_path);
        reader.setAutoTransform(true); // photos from phones carry their turn in EXIF
        reader.setDecideFormatFromContent(true);
        QSize size = reader.size();
        const int edge = qMax(m_wanted.width(), m_wanted.height());
        if (size.isValid() && edge > 0 && (size.width() > edge || size.height() > edge)) {
            size.scale(edge, edge, Qt::KeepAspectRatio);
            reader.setScaledSize(size.expandedTo(QSize(1, 1)));
        }
        m_image = reader.read();
    }

    void readPage()
    {
#ifdef FYLZ_HAS_PDF
        QPdfDocument document;
        document.load(m_path);
        if (m_page < 0 || m_page >= document.pageCount())
            return;
        QSizeF size = document.pagePointSize(m_page);
        const qreal width = m_wanted.width() > 0 ? m_wanted.width() : 1200;
        size *= width / qMax(size.width(), 1.0);
        QImage page = document.render(m_page, size.toSize().boundedTo(QSize(4000, 8000)));
        // A page has no paper of its own: without this, black text on nothing.
        m_image = QImage(page.size(), QImage::Format_RGB32);
        m_image.fill(Qt::white);
        QPainter painter(&m_image);
        painter.drawImage(0, 0, page);
#endif
    }

    Thumbnails::Kind m_kind;
    QString m_path;
    int m_page = 0;
    QSize m_wanted;
    QImage m_image;
    std::atomic_bool m_cancelled { false };
};

} // namespace

Thumbnails::Thumbnails(Kind kind) : m_kind(kind)
{
    // Half the cores: scrolling through a camera folder should not stall the rest.
    m_pool.setMaxThreadCount(qMax(1, QThread::idealThreadCount() / 2));
}

Thumbnails::~Thumbnails()
{
    m_pool.clear();
    m_pool.waitForDone();
}

QQuickImageResponse *Thumbnails::requestImageResponse(const QString &id, const QSize &wanted)
{
    auto *response = new Response(m_kind, id, wanted);
    m_pool.start(response);
    return response;
}
