#include "glyph.h"

#include <QHash>
#include <QPainter>
#include <QPainterPath>

namespace {

// M x y, L x y, Q cx cy x y, C ax ay bx by x y, Z; O cx cy r is a circle, R x y w h r a rounded
// box; a leading F fills instead of drawing the outline.
const QHash<QString, const char *> &drawings()
{
    static const QHash<QString, const char *> all = {
        { "folder", "F M 2.5 6.5 Q 2.5 5 4 5 L 5 5 C 6 5 5.9 3 7.2 3 L 11 3 C 12.3 3 12.2 5 13.2 5 L 20 5 Q 21.5 5 21.5 6.5 L 21.5 18.5 Q 21.5 20 20 20 L 4 20 Q 2.5 20 2.5 18.5 Z" },
        { "home", "M 4 11 L 12 4.5 L 20 11 M 6 9.6 L 6 18.5 Q 6 19.5 7 19.5 L 17 19.5 Q 18 19.5 18 18.5 L 18 9.6" },
        { "desktop", "R 3.5 5 17 11 1.8 M 9 19.5 L 15 19.5 M 12 16 L 12 19.5" },
        { "document", "M 7.5 3.5 L 14 3.5 L 18.5 8 L 18.5 18.5 Q 18.5 20.5 16.5 20.5 L 7.5 20.5 Q 5.5 20.5 5.5 18.5 L 5.5 5.5 Q 5.5 3.5 7.5 3.5 Z M 13.5 3.8 L 13.5 8.5 L 18.2 8.5" },
        { "text", "M 7.5 3.5 L 14 3.5 L 18.5 8 L 18.5 18.5 Q 18.5 20.5 16.5 20.5 L 7.5 20.5 Q 5.5 20.5 5.5 18.5 L 5.5 5.5 Q 5.5 3.5 7.5 3.5 Z M 9 12 L 15 12 M 9 15.5 L 13 15.5" },
        { "pdf", "M 7.5 3.5 L 14 3.5 L 18.5 8 L 18.5 18.5 Q 18.5 20.5 16.5 20.5 L 7.5 20.5 Q 5.5 20.5 5.5 18.5 L 5.5 5.5 Q 5.5 3.5 7.5 3.5 Z R 8.8 11.5 6.4 5 1" },
        { "other", "M 7.5 3.5 L 14 3.5 L 18.5 8 L 18.5 18.5 Q 18.5 20.5 16.5 20.5 L 7.5 20.5 Q 5.5 20.5 5.5 18.5 L 5.5 5.5 Q 5.5 3.5 7.5 3.5 Z" },
        { "image", "R 3.5 4.5 17 15 2.4 O 8.6 9.4 1.5 M 4 17 L 9 12.8 L 12 15.4 L 15.5 11.6 L 20.2 16" },
        { "video", "R 3.5 5 17 14 2.4 M 10 9 L 15 12 L 10 15 Z" },
        { "audio", "O 7.2 17 2.5 O 16.8 15.5 2.5 M 9.7 17 L 9.7 6.5 L 19.3 4.5 L 19.3 15.5" },
        { "archive", "R 3.5 4.5 17 4.5 1.2 M 5 9 L 5 18 Q 5 19.5 6.5 19.5 L 17.5 19.5 Q 19 19.5 19 18 L 19 9 M 10 12.5 L 14 12.5" },
        { "app", "R 4 4 6.5 6.5 1.6 R 13.5 4 6.5 6.5 1.6 R 4 13.5 6.5 6.5 1.6 R 13.5 13.5 6.5 6.5 1.6" },
        { "font", "M 5 19 L 12 4.5 L 19 19 M 7.8 13.5 L 16.2 13.5" },
        { "download", "M 12 4 L 12 14.5 M 7.5 10.2 L 12 14.7 L 16.5 10.2 M 5 19.5 L 19 19.5" },
        { "drive", "R 3.5 7 17 10 2.2 M 7 12 L 12 12 O 16.8 12 0.6" },
        { "trash", "M 4.5 6.5 L 19.5 6.5 M 9.5 6.2 L 9.5 5 Q 9.5 4 10.5 4 L 13.5 4 Q 14.5 4 14.5 5 L 14.5 6.2 M 6.3 6.7 L 7 18.4 Q 7.1 20 8.7 20 L 15.3 20 Q 16.9 20 17 18.4 L 17.7 6.7 M 10.2 10.5 L 10.2 16 M 13.8 10.5 L 13.8 16" },
        { "search", "O 10.8 10.8 6.3 M 15.5 15.5 L 20 20" },
        { "menu", "M 4 7.5 L 20 7.5 M 4 12 L 20 12 M 4 16.5 L 14 16.5" },
        { "more", "O 12 5.5 0.7 O 12 12 0.7 O 12 18.5 0.7" },
        { "list", "M 8.5 6.5 L 20 6.5 M 8.5 12 L 20 12 M 8.5 17.5 L 20 17.5 O 4.6 6.5 0.6 O 4.6 12 0.6 O 4.6 17.5 0.6" },
        { "grid", "R 4 4 6.5 6.5 1.6 R 13.5 4 6.5 6.5 1.6 R 4 13.5 6.5 6.5 1.6 R 13.5 13.5 6.5 6.5 1.6" },
        { "back", "M 14.5 5.5 L 8 12 L 14.5 18.5" },
        { "forward", "M 9.5 5.5 L 16 12 L 9.5 18.5" },
        { "up", "M 12 19 L 12 5.5 M 6 11.5 L 12 5.5 L 18 11.5" },
        { "close", "M 6 6 L 18 18 M 18 6 L 6 18" },
        { "check", "M 5 12.5 L 10 17.5 L 19.5 7" },
        { "plus", "M 12 5 L 12 19 M 5 12 L 19 12" },
        { "copy", "R 8.5 8.5 11.5 11.5 2 M 15.5 8.3 L 15.5 6 Q 15.5 4 13.5 4 L 6 4 Q 4 4 4 6 L 4 13.5 Q 4 15.5 6 15.5 L 8.3 15.5" },
        { "move", "M 4 12 L 19 12 M 13 6 L 19 12 L 13 18" },
        { "rename", "M 5 19 L 5.8 15 L 16 4.8 Q 17 3.9 18 4.8 L 19.2 6 Q 20.1 7 19.2 8 L 9 18.2 Z M 14.3 6.6 L 17.4 9.7" },
        { "pack", "R 3.5 4.5 17 4.5 1.2 M 5 9 L 5 18 Q 5 19.5 6.5 19.5 L 17.5 19.5 Q 19 19.5 19 18 L 19 9 M 12 11.5 L 12 16.5 M 9.8 14.4 L 12 16.6 L 14.2 14.4" },
        { "unpack", "R 3.5 4.5 17 4.5 1.2 M 5 9 L 5 18 Q 5 19.5 6.5 19.5 L 17.5 19.5 Q 19 19.5 19 18 L 19 9 M 12 16.7 L 12 11.7 M 9.8 13.8 L 12 11.6 L 14.2 13.8" },
        { "lock", "R 5 10.5 14 9.5 2.2 M 8 10.3 L 8 8 C 8 2.7 16 2.7 16 8 L 16 10.3" },
        { "info", "O 12 12 8 M 12 11.2 L 12 16 O 12 8.2 0.4" },
        { "eye", "M 3 12 C 7 5.2 17 5.2 21 12 C 17 18.8 7 18.8 3 12 Z O 12 12 2.8" },
        { "open", "M 13.5 4.5 L 19.5 4.5 L 19.5 10.5 M 19.2 4.8 L 11.5 12.5 M 17.5 14 L 17.5 17.5 Q 17.5 19.5 15.5 19.5 L 6.5 19.5 Q 4.5 19.5 4.5 17.5 L 4.5 8.5 Q 4.5 6.5 6.5 6.5 L 10 6.5" },
        { "undo", "M 8.5 5 L 4.5 9 L 8.5 13 M 4.8 9 L 14 9 C 21 9 21 19 14 19 L 9.5 19" },
        { "play", "F M 8 5.5 L 19 12 L 8 18.5 Z" },
        { "pause", "M 8.5 6 L 8.5 18 M 15.5 6 L 15.5 18" },
        { "link", "M 10 14 L 14 10 M 11 7.2 L 13 5.2 C 16.5 2 22 7.5 18.8 11 L 16.8 13 M 13 16.8 L 11 18.8 C 7.5 22 2 16.5 5.2 13 L 7.2 11" },
    };
    return all;
}

struct Drawing
{
    QPainterPath path;
    bool filled = false;
};

Drawing parse(const char *source)
{
    Drawing drawing;
    const QStringList words = QString::fromLatin1(source).split(QLatin1Char(' '));
    int at = 0;
    const auto number = [&words, &at] { return at < words.size() ? words.at(at++).toDouble() : 0.0; };
    const auto point = [&number] {
        const double x = number();
        return QPointF(x, number());
    };
    while (at < words.size()) {
        const QString word = words.at(at++);
        switch (word.isEmpty() ? ' ' : word.at(0).toLatin1()) {
        case 'F':
            drawing.filled = true;
            break;
        case 'M':
            drawing.path.moveTo(point());
            break;
        case 'L':
            drawing.path.lineTo(point());
            break;
        case 'Q': {
            const QPointF control = point();
            drawing.path.quadTo(control, point());
            break;
        }
        case 'C': {
            const QPointF a = point();
            const QPointF b = point();
            drawing.path.cubicTo(a, b, point());
            break;
        }
        case 'Z':
            drawing.path.closeSubpath();
            break;
        case 'O': {
            const QPointF centre = point();
            const double radius = number();
            drawing.path.addEllipse(centre, radius, radius);
            break;
        }
        case 'R': {
            const QPointF corner = point();
            const QPointF size = point();
            const double radius = number();
            drawing.path.addRoundedRect(QRectF(corner, QSizeF(size.x(), size.y())), radius, radius);
            break;
        }
        default:
            break;
        }
    }
    return drawing;
}

const Drawing &drawing(const QString &name)
{
    static QHash<QString, Drawing> parsed;
    auto found = parsed.find(name);
    if (found == parsed.end())
        found = parsed.insert(name, parse(drawings().value(name, "")));
    return found.value();
}

} // namespace

Glyph::Glyph(QQuickItem *parent) : QQuickPaintedItem(parent)
{
    setAntialiasing(true);
    connect(this, &Glyph::changed, this, [this] { update(); });
}

bool Glyph::has(const QString &name)
{
    return drawings().contains(name);
}

void Glyph::setName(const QString &name)
{
    if (m_name == name)
        return;
    m_name = name;
    emit changed();
}

void Glyph::setColor(const QColor &color)
{
    if (m_color == color)
        return;
    m_color = color;
    emit changed();
}

void Glyph::setWeight(qreal weight)
{
    if (qFuzzyCompare(m_weight, weight))
        return;
    m_weight = weight;
    emit changed();
}

void Glyph::paint(QPainter *painter)
{
    const Drawing &shape = drawing(m_name);
    const qreal edge = qMin(width(), height());
    painter->setRenderHint(QPainter::Antialiasing);
    painter->translate((width() - edge) / 2, (height() - edge) / 2);
    painter->scale(edge / 24, edge / 24);
    if (shape.filled) {
        painter->fillPath(shape.path, m_color);
        return;
    }
    QPen pen(m_color, m_weight, Qt::SolidLine, Qt::RoundCap, Qt::RoundJoin);
    painter->strokePath(shape.path, pen);
}
