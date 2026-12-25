#pragma once

#include <QColor>
#include <QQuickPaintedItem>

// A line icon on a 24 by 24 grid, in one colour, sharp at any size. Drawn here rather than loaded,
// so it needs no SVG plugin and follows the theme.
class Glyph : public QQuickPaintedItem
{
    Q_OBJECT
    Q_PROPERTY(QString name READ name WRITE setName NOTIFY changed)
    Q_PROPERTY(QColor color READ color WRITE setColor NOTIFY changed)
    // Width of the line in grid units.
    Q_PROPERTY(qreal weight READ weight WRITE setWeight NOTIFY changed)

public:
    explicit Glyph(QQuickItem *parent = nullptr);

    QString name() const { return m_name; }
    QColor color() const { return m_color; }
    qreal weight() const { return m_weight; }
    void setName(const QString &name);
    void setColor(const QColor &color);
    void setWeight(qreal weight);

    void paint(QPainter *painter) override;

    static bool has(const QString &name);

signals:
    void changed();

private:
    QString m_name;
    QColor m_color = Qt::black;
    qreal m_weight = 1.6;
};
