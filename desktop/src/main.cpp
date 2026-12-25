#include <QFileInfo>
#include <QGuiApplication>
#include <QIcon>
#include <QTimer>

#include <cstdio>

#include "foldermodel.h"
#include "shell.h"

namespace {

// `fylz --check folder`: opens the real window, waits for the folder's rows and leaves. What the
// packages are tried with after they are installed.
int check(QGuiApplication &app, Shell &shell, const QString &path)
{
    // Home opens first, or is passed over when the folder that was given comes quickly.
    const QString wanted = path.isEmpty() ? QString() : QFileInfo(path).absoluteFilePath();
    QObject::connect(&shell.folder(), &FolderModel::opened, &app, [&shell, wanted] {
        if (!wanted.isEmpty() && shell.folder().path() != wanted)
            return;
        std::printf("Fylz %s: %d rows\n", FYLZ_VERSION, shell.folder().count());
        std::fflush(stdout);
        QTimer::singleShot(500, qApp, [] { QCoreApplication::exit(0); });
    });
    QTimer::singleShot(30000, &app, [] { QCoreApplication::exit(3); });
    return app.exec();
}

} // namespace

int main(int argc, char *argv[])
{
    Shell::prepare();
    QGuiApplication app(argc, argv);
    app.setWindowIcon(QIcon(QStringLiteral(":/icons/fylz.png")));
    QString path;
    bool checking = false;
    const QStringList arguments = app.arguments().mid(1);
    for (const QString &argument : arguments) {
        if (argument == QLatin1String("--check"))
            checking = true;
        else if (!argument.startsWith(QLatin1Char('-')))
            path = argument;
    }
    Shell shell;
    if (!shell.open(path))
        return 1;
    return checking ? check(app, shell, path) : app.exec();
}
