// Drives the real window the way a person does, with a mouse, a keyboard and a finger, over real
// files in a temporary home. What it checks is on the disk, not in the interface's own state.

#include <QClipboard>
#include <QDir>
#include <QGuiApplication>
#include <QImage>
#include <QPainter>
#include <QQuickItem>
#include <QQuickWindow>
#include <QSignalSpy>
#include <QStyleHints>
#include <QTemporaryDir>
#include <QtTest>

#include "app.h"
#include "foldermodel.h"
#include "jobs.h"
#include "shell.h"

namespace {

QByteArray read(const QString &path)
{
    QFile file(path);
    return file.open(QIODevice::ReadOnly) ? file.readAll() : QByteArray("<missing>");
}

void write(const QString &path, const QByteArray &data)
{
    QDir().mkpath(QFileInfo(path).path());
    QFile file(path);
    QVERIFY2(file.open(QIODevice::WriteOnly), qPrintable(path));
    file.write(data);
}

QStringList names(const QString &folder)
{
    return QDir(folder).entryList(QDir::AllEntries | QDir::NoDotAndDotDot, QDir::Name);
}

bool showing(const QQuickItem *item)
{
    for (; item != nullptr; item = item->parentItem()) {
        if (!item->isVisible() || item->opacity() < 0.05)
            return false;
    }
    return true;
}

} // namespace

class WindowTest : public QObject
{
    Q_OBJECT

private:
    QTemporaryDir m_home;
    std::unique_ptr<Shell> m_shell;
    QQuickWindow *m_window = nullptr;

    QString at(const QString &path) const { return m_shell->app().home() + QLatin1Char('/') + path; }
    FolderModel &rows() { return m_shell->folder(); }

    template <typename Match>
    QQuickItem *search(QQuickItem *from, const Match &match)
    {
        // Later children are drawn on top.
        const QList<QQuickItem *> children = from->childItems();
        for (int i = int(children.size()) - 1; i >= 0; --i) {
            if (QQuickItem *found = search(children.at(i), match))
                return found;
        }
        return match(from) ? from : nullptr;
    }

    QQuickItem *withText(const QString &text)
    {
        return search(m_window->contentItem(), [&text](QQuickItem *item) {
            return item->property("text").toString() == text && item->width() > 0 && showing(item);
        });
    }
    QQuickItem *withLabel(const QString &label)
    {
        return search(m_window->contentItem(), [&label](QQuickItem *item) {
            return item->property("label").toString() == label && showing(item)
                && item->property("glyph").isValid();
        });
    }
    static QPoint centre(QQuickItem *item)
    {
        if (item == nullptr) {
            QTest::qFail("nothing there to press", __FILE__, __LINE__);
            return {};
        }
        return item->mapToScene(QPointF(item->width() / 2, item->height() / 2)).toPoint();
    }
    void click(QQuickItem *item, Qt::KeyboardModifiers modifiers = Qt::NoModifier,
               Qt::MouseButton button = Qt::LeftButton)
    {
        QTest::mouseClick(m_window, button, modifiers, centre(item));
        // Two single clicks must not become a double one.
        QTest::qWait(QGuiApplication::styleHints()->mouseDoubleClickInterval() + 20);
    }
    void doubleClick(QQuickItem *item)
    {
        QTest::mouseDClick(m_window, Qt::LeftButton, Qt::NoModifier, centre(item));
    }
    void type(const QString &text)
    {
        for (const QChar c : text)
            QTest::keyClick(m_window, c.toLatin1());
    }
    void go(const QString &path)
    {
        QSignalSpy opened(&rows(), &FolderModel::opened);
        QVariantMap place { { QStringLiteral("kind"), QStringLiteral("folder") },
                            { QStringLiteral("path"), path } };
        QMetaObject::invokeMethod(m_window, "settle", Q_ARG(QVariant, QVariant(place)));
        if (opened.isEmpty())
            opened.wait();
        QTest::qWait(80); // the rows take their places with the next frame
    }

    static QString trash()
    {
#ifdef Q_OS_WIN
        return QStringLiteral("Recycle Bin");
#else
        return QStringLiteral("Trash");
#endif
    }
    static QString inTheTrash()
    {
#ifdef Q_OS_WIN
        return QStringLiteral("the Recycle Bin");
#else
        return QStringLiteral("the trash");
#endif
    }

    // Kept only when asked for: FYLZ_SHOTS names the folder.
    void shot(const QString &name)
    {
        const QString folder = qEnvironmentVariable("FYLZ_SHOTS");
        if (folder.isEmpty())
            return;
        QTest::qWait(400); // let the motion end
        QDir().mkpath(folder);
        const QImage image = m_window->grabWindow().convertToFormat(QImage::Format_RGB32);
        image.save(folder + QLatin1Char('/') + name + QStringLiteral(".jpg"), "JPG", 72);
    }

private slots:
    void initTestCase()
    {
        const QString home = QFileInfo(m_home.path()).canonicalFilePath();
        qputenv("FYLZ_HOME", home.toUtf8());
#ifndef Q_OS_WIN
        qputenv("HOME", home.toLocal8Bit());
        qputenv("XDG_DATA_HOME", (home + "/.local/share").toLocal8Bit());
        qputenv("XDG_CONFIG_HOME", (home + "/.config").toLocal8Bit());
#endif
        for (const char *folder : { "Documents", "Downloads", "Pictures", "Music", "Videos", "Work" })
            QDir().mkpath(home + QLatin1Char('/') + QLatin1String(folder));
        write(home + "/Reading list.txt", "Christopher Alexander, A Pattern Language\nEdward Tufte, Envisioning Information\nItalo Calvino, Invisible Cities\n");
        write(home + "/budget 2026.csv", "month,rent,food\nJanuary,1200,410\nFebruary,1200,388\n");
        write(home + "/Documents/letter.txt", "Dear all,\n");
        write(home + "/Documents/plans/first floor.txt", "walls\n");
        write(home + "/Work/letter.txt", "another letter\n");
        write(home + "/song.mp3", QByteArray(5400000, 'x'));
        QImage picture(900, 600, QImage::Format_RGB32);
        QLinearGradient sky(0, 0, 0, 600);
        sky.setColorAt(0, QColor("#f3c9a0"));
        sky.setColorAt(1, QColor("#3f6f8f"));
        QPainter painter(&picture);
        painter.fillRect(picture.rect(), sky);
        painter.setBrush(QColor("#fff3dc"));
        painter.setPen(Qt::NoPen);
        painter.drawEllipse(QPoint(620, 210), 70, 70);
        painter.end();
        QVERIFY(picture.save(home + "/Lake at dusk.png"));
        QVERIFY(picture.scaled(300, 200).save(home + "/Pictures/small.png"));

        m_shell = std::make_unique<Shell>();
        QSignalSpy opened(&rows(), &FolderModel::opened);
        QVERIFY(m_shell->open(home));
        m_window = qobject_cast<QQuickWindow *>(m_shell->engine().rootObjects().value(0));
        QVERIFY(m_window != nullptr);
        m_window->resize(1080, 700);
        QVERIFY(QTest::qWaitForWindowExposed(m_window));
        QTRY_VERIFY(rows().count() > 0);
    }

    void init()
    {
        // Every test starts at home with nothing selected.
        go(m_shell->app().home());
        rows().clearSelection();
    }

    void homeIsListed()
    {
        QTRY_VERIFY(withText(QStringLiteral("Reading list.txt")));
        QVERIFY(withText(trash()));
        QCOMPARE(rows().get(0).value(QStringLiteral("folder")).toBool(), true);
        shot(QStringLiteral("home"));
    }

    void aFolderOpensAndBackReturns()
    {
        doubleClick(withText(QStringLiteral("Work")));
        QTRY_VERIFY(withText(QStringLiteral("letter.txt")));
        QTRY_VERIFY(rows().rowOf(at(QStringLiteral("Work/letter.txt"))) == 0);
        click(withLabel(QStringLiteral("Back")));
        QTRY_VERIFY(rows().rowOf(at(QStringLiteral("Reading list.txt"))) >= 0);
        // The folder we came from is pointed out.
        QTRY_COMPARE(rows().selectedPaths(), QStringList { at(QStringLiteral("Work")) });
    }

    void aNewFolderIsMadeAndRenamed()
    {
        QTest::keyClick(m_window, Qt::Key_N, Qt::ControlModifier | Qt::ShiftModifier);
        QTRY_VERIFY(withText(QStringLiteral("New folder")));
        type(QStringLiteral("Trip"));
        QTest::keyClick(m_window, Qt::Key_Return);
        QTRY_VERIFY(QFileInfo(at(QStringLiteral("Trip"))).isDir());
        QTRY_COMPARE(rows().selectedPaths(), QStringList { at(QStringLiteral("Trip")) });
        QTest::keyClick(m_window, Qt::Key_F2);
        QTRY_VERIFY(withText(QStringLiteral("Cancel")));
        shot(QStringLiteral("rename"));
        // A taken name is refused and said so, and the sheet stays.
        type(QStringLiteral("Work"));
        QTest::keyClick(m_window, Qt::Key_Return);
        QTRY_VERIFY(withText(QStringLiteral("There is already something called Work.")));
        for (int i = 0; i < 4; ++i)
            QTest::keyClick(m_window, Qt::Key_Backspace);
        type(QStringLiteral("Voyage"));
        QTest::keyClick(m_window, Qt::Key_Return);
        QTRY_VERIFY(QFileInfo(at(QStringLiteral("Voyage"))).isDir());
        QVERIFY(!QFileInfo::exists(at(QStringLiteral("Trip"))));
        QVERIFY(QDir().rmdir(at(QStringLiteral("Voyage"))));
    }

    void copyAndPasteAskAboutATakenName()
    {
        go(at(QStringLiteral("Documents")));
        click(withText(QStringLiteral("letter.txt")));
        QTest::keyClick(m_window, Qt::Key_C, Qt::ControlModifier);
        go(at(QStringLiteral("Work")));
        QTest::keyClick(m_window, Qt::Key_V, Qt::ControlModifier);
        QTRY_VERIFY(withText(QStringLiteral("letter.txt is there already")));
        shot(QStringLiteral("conflict"));
        click(withText(QStringLiteral("Keep both")));
        QTRY_COMPARE(names(at(QStringLiteral("Work"))),
                     (QStringList { QStringLiteral("letter (2).txt"), QStringLiteral("letter.txt") }));
        QCOMPARE(read(at(QStringLiteral("Work/letter.txt"))), QByteArray("another letter\n"));
        QCOMPARE(read(at(QStringLiteral("Work/letter (2).txt"))), QByteArray("Dear all,\n"));
        QCOMPARE(read(at(QStringLiteral("Documents/letter.txt"))), QByteArray("Dear all,\n"));
    }

    void cutAndPasteMoves()
    {
        write(at(QStringLiteral("Work/moving/deep/a.txt")), "A");
        go(at(QStringLiteral("Work")));
        QTRY_VERIFY(withText(QStringLiteral("moving")));
        click(withText(QStringLiteral("moving")));
        QTest::keyClick(m_window, Qt::Key_X, Qt::ControlModifier);
        go(at(QStringLiteral("Documents")));
        QTest::keyClick(m_window, Qt::Key_V, Qt::ControlModifier);
        QTRY_COMPARE(read(at(QStringLiteral("Documents/moving/deep/a.txt"))), QByteArray("A"));
        QTRY_VERIFY(!QFileInfo::exists(at(QStringLiteral("Work/moving"))));
        QVERIFY(QDir(at(QStringLiteral("Documents/moving"))).removeRecursively());
    }

    void theTrashTakesAndGivesBack()
    {
        write(at(QStringLiteral("Work/old.txt")), "old");
        go(at(QStringLiteral("Work")));
        QTRY_VERIFY(withText(QStringLiteral("old.txt")));
        click(withText(QStringLiteral("old.txt")));
        QTest::keyClick(m_window, Qt::Key_Delete);
        QTRY_VERIFY(!QFileInfo::exists(at(QStringLiteral("Work/old.txt"))));
        if (!m_shell->app().hasTrashView()) {
            // The system shows its own. That it is there and not gone is for the system to say.
            QTRY_VERIFY(withText(QStringLiteral("Moved to %1").arg(inTheTrash())));
            QFile beside(at(QStringLiteral("Work/other.txt")));
            QVERIFY(beside.open(QIODevice::WriteOnly) && beside.write("other") == 5);
            beside.close();
            QVERIFY(beside.moveToTrash());
            QVERIFY(QFileInfo::exists(beside.fileName())); // now a path in the trash
            return;
        }
        QTRY_VERIFY(withText(QStringLiteral("Undo")));
        shot(QStringLiteral("undo"));
        click(withText(QStringLiteral("Undo")));
        QTRY_COMPARE(read(at(QStringLiteral("Work/old.txt"))), QByteArray("old"));

        rows().selectPaths({ at(QStringLiteral("Work/old.txt")) });
        QTest::keyClick(m_window, Qt::Key_Delete);
        QTRY_VERIFY(!QFileInfo::exists(at(QStringLiteral("Work/old.txt"))));
        click(withText(trash()));
        QTRY_COMPARE(rows().count(), 1);
        QTRY_VERIFY(withText(QStringLiteral("old.txt")));
        click(withText(QStringLiteral("old.txt")));
        QTRY_VERIFY(withLabel(QStringLiteral("Put back")));
        shot(QStringLiteral("trash"));
        click(withLabel(QStringLiteral("Delete for good")));
        QTRY_VERIFY(withText(QStringLiteral("Delete old.txt for good?")));
        QCOMPARE(rows().count(), 1); // nothing happens before the answer
        click(withText(QStringLiteral("Delete")));
        QTRY_COMPARE(rows().count(), 0);
    }

    void aPasswordProtectsAnArchive()
    {
        go(at(QStringLiteral("Documents")));
        QTRY_VERIFY(withText(QStringLiteral("plans")));
        click(withText(QStringLiteral("plans")));
        QMetaObject::invokeMethod(m_window, "packSelected");
        QTRY_VERIFY(withText(QStringLiteral("Pack plans")));
        QTest::keyClick(m_window, Qt::Key_Tab);
        for (int i = 0; i < 4; ++i)
            QTest::keyClick(m_window, Qt::Key_Tab);
        type(QStringLiteral("open sesame"));
        shot(QStringLiteral("pack"));
        click(withText(QStringLiteral("Pack")));
        QTRY_VERIFY(QFileInfo(at(QStringLiteral("Documents/plans.zip"))).isFile());
        QVERIFY(!read(at(QStringLiteral("Documents/plans.zip"))).contains("walls"));

        QTRY_VERIFY(withText(QStringLiteral("plans.zip")));
        QTest::qWait(500);
        doubleClick(withText(QStringLiteral("plans.zip")));
        QTRY_VERIFY(rows().get(0).value(QStringLiteral("path")) == QStringLiteral("plans"));
        doubleClick(withText(QStringLiteral("plans")));
        QTRY_VERIFY(withText(QStringLiteral("first floor.txt")));
        shot(QStringLiteral("archive"));
        doubleClick(withText(QStringLiteral("first floor.txt")));
        QTRY_VERIFY(withText(QStringLiteral("plans.zip has a password")));
        type(QStringLiteral("wrong"));
        QTest::keyClick(m_window, Qt::Key_Return);
        QTRY_VERIFY(withText(QStringLiteral("That password is not right")));
        shot(QStringLiteral("password"));
        type(QStringLiteral("open sesame"));
        QTest::keyClick(m_window, Qt::Key_Return);
        QTRY_VERIFY(withText(QStringLiteral("walls\n")));
        QTest::keyClick(m_window, Qt::Key_Escape);

        // Unpacking a selection puts it beside the archive, next to what has the name already.
        QTRY_VERIFY(!withText(QStringLiteral("walls\n")));
        click(withText(QStringLiteral("first floor.txt")));
        click(withLabel(QStringLiteral("Unpack")));
        QTRY_COMPARE(read(at(QStringLiteral("Documents/first floor.txt"))), QByteArray("walls\n"));
        QVERIFY(QFile::remove(at(QStringLiteral("Documents/first floor.txt"))));
        QVERIFY(QFile::remove(at(QStringLiteral("Documents/plans.zip"))));
    }

    void picturesAndTextAreShown()
    {
        QTRY_VERIFY(withText(QStringLiteral("Lake at dusk.png")));
        doubleClick(withText(QStringLiteral("Lake at dusk.png")));
        QTRY_VERIFY(withLabel(QStringLiteral("Open in another app")));
        QQuickItem *picture = nullptr;
        QTRY_VERIFY((picture = search(m_window->contentItem(), [](QQuickItem *item) {
            return item->inherits("QQuickImage") && item->width() > 300 && showing(item)
                && item->property("status").toInt() == 1;
        })));
        shot(QStringLiteral("picture"));
        QTest::keyClick(m_window, Qt::Key_Escape);
        QTRY_VERIFY(!withLabel(QStringLiteral("Open in another app")));
        click(withText(QStringLiteral("Reading list.txt")));
        QTest::keyClick(m_window, Qt::Key_Space);
        QTRY_VERIFY(search(m_window->contentItem(), [](QQuickItem *item) {
            return item->property("text").toString().contains(QStringLiteral("Invisible Cities")) && showing(item);
        }));
        shot(QStringLiteral("text"));
        QTest::keyClick(m_window, Qt::Key_Escape);
        QTRY_VERIFY(!withLabel(QStringLiteral("Open in another app")));
    }

    void searchLooksBelow()
    {
        QTest::keyClick(m_window, Qt::Key_F, Qt::ControlModifier);
        type(QStringLiteral("floor"));
        QTRY_VERIFY(withText(QStringLiteral("first floor.txt")));
        QTRY_COMPARE(rows().count(), 1);
        shot(QStringLiteral("search"));
        QTest::keyClick(m_window, Qt::Key_Escape);
        QTRY_VERIFY(rows().count() > 5);
    }

    void detailsAndMenus()
    {
        click(withText(QStringLiteral("Lake at dusk.png")), Qt::NoModifier, Qt::RightButton);
        QTRY_VERIFY(withText(QStringLiteral("Move to %1").arg(inTheTrash())));
        shot(QStringLiteral("menu"));
        click(withText(QStringLiteral("Details")));
        QTRY_VERIFY(withText(QStringLiteral("PNG image")));
        QTRY_VERIFY(!withText(QStringLiteral("\u2026")));
        shot(QStringLiteral("details"));
        QTest::keyClick(m_window, Qt::Key_Escape);
        QTRY_VERIFY(!withText(QStringLiteral("PNG image")));
    }

    void iconsAndDarkColours()
    {
        QMetaObject::invokeMethod(m_window, "setView", Q_ARG(QVariant, QVariant(QStringLiteral("grid"))));
        QTest::keyClick(m_window, Qt::Key_A, Qt::ControlModifier);
        QTRY_COMPARE(rows().selectedCount(), rows().count());
        rows().clearSelection();
        shot(QStringLiteral("icons"));
        click(withLabel(QStringLiteral("More")));
        QTRY_VERIFY(withText(QStringLiteral("Dark colours")));
        click(withText(QStringLiteral("Dark colours")));
        shot(QStringLiteral("dark"));
        QMetaObject::invokeMethod(m_window, "setView", Q_ARG(QVariant, QVariant(QStringLiteral("list"))));
    }

    // Last: from here on the window is a phone.
    void aFingerOpensHoldsAndCopies()
    {
        m_window->resize(400, 780);
        QTRY_COMPARE(m_window->width(), 400);
        QTRY_VERIFY(!m_window->property("wide").toBool());
        m_window->setProperty("touch", true);
        rows().clearSelection();
#if QT_VERSION < QT_VERSION_CHECK(6, 0, 0)
        QTouchDevice *finger = QTest::createTouchDevice();
#else
        QPointingDevice *finger = QTest::createTouchDevice();
#endif
        const auto tap = [this, finger](QQuickItem *item, int hold) {
            const QPoint where = centre(item);
            QTest::touchEvent(m_window, finger).press(0, where, m_window);
            QTest::qWait(hold);
            QTest::touchEvent(m_window, finger).release(0, where, m_window);
            QTest::qWait(QGuiApplication::styleHints()->mouseDoubleClickInterval() + 20);
        };
        shot(QStringLiteral("phone"));
        QTRY_VERIFY(withText(QStringLiteral("budget 2026.csv")));
        tap(withText(QStringLiteral("budget 2026.csv")), 1100);
        QTRY_COMPARE(rows().selectedCount(), 1);
        tap(withText(QStringLiteral("Reading list.txt")), 40);
        QTRY_COMPARE(rows().selectedCount(), 2);
        shot(QStringLiteral("phone-selected"));
        tap(withLabel(QStringLiteral("Copy")), 40);
        QTRY_COMPARE(rows().selectedCount(), 0);
        tap(withText(QStringLiteral("Work")), 40);
        QTRY_VERIFY(withText(QStringLiteral("Copy here")));
        shot(QStringLiteral("phone-carry"));
        tap(withText(QStringLiteral("Copy here")), 40);
        QTRY_VERIFY(QFileInfo::exists(at(QStringLiteral("Work/budget 2026.csv"))));
        QTRY_VERIFY(QFileInfo::exists(at(QStringLiteral("Work/Reading list.txt"))));
        QMetaObject::invokeMethod(m_window, "openDrawer");
        shot(QStringLiteral("phone-places"));
    }

    void cleanupTestCase()
    {
        m_shell.reset();
    }
};

int main(int argc, char **argv)
{
    Shell::prepare();
    QCoreApplication::setApplicationName(QStringLiteral("fylz-window-test"));
    QGuiApplication app(argc, argv);
    WindowTest test;
    return QTest::qExec(&test, argc, argv);
}

#include "window_test.moc"
