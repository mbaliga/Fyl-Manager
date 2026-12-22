#pragma once

#include <QQmlApplicationEngine>
#include <QString>

#include <memory>

class App;
class FolderModel;
class Jobs;

// The window with everything behind it, as the app starts it and as the window test does.
class Shell
{
public:
    Shell();
    ~Shell();

    // Opens the window at `path`, a folder or an archive; home when it is empty.
    bool open(const QString &path);

    QQmlApplicationEngine &engine() { return *m_engine; }
    App &app() { return *m_app; }
    Jobs &jobs() { return *m_jobs; }
    FolderModel &folder() { return *m_folder; }

    // Once, before the application object: attributes Qt reads only then.
    static void prepare();

private:
    std::unique_ptr<App> m_app;
    std::unique_ptr<Jobs> m_jobs;
    std::unique_ptr<FolderModel> m_folder;
    std::unique_ptr<QQmlApplicationEngine> m_engine;
};
