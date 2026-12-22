#include <QGuiApplication>
#include <QIcon>

#include "shell.h"

int main(int argc, char *argv[])
{
    Shell::prepare();
    QGuiApplication app(argc, argv);
    app.setWindowIcon(QIcon(QStringLiteral(":/icons/fylz.png")));
    const QStringList arguments = app.arguments();
    QString path;
    for (int i = 1; i < arguments.size(); ++i) {
        if (!arguments.at(i).startsWith(QLatin1Char('-')))
            path = arguments.at(i);
    }
    Shell shell;
    if (!shell.open(path))
        return 1;
    return app.exec();
}
