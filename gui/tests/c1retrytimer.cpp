#include "c1retrytiming.h"
#include <QCoreApplication>
#include <QElapsedTimer>
#include <QTimer>

int main(int argc, char **argv)
{
    QCoreApplication app(argc, argv);
    QElapsedTimer elapsed;
    elapsed.start();
    bool retried = false;
    bool checkedEarly = false;
    bool cancelledRan = false;
    bool tooEarly = false;

    QTimer::singleShot(C1RetryTiming::delay, Qt::PreciseTimer, &app, [&] {
        tooEarly = elapsed.elapsed() < 6000;
        retried = true;
        app.quit();
    });
    QTimer::singleShot(std::chrono::milliseconds(100), &app, [&] {
        checkedEarly = true;
        tooEarly = retried;
    });
    auto *closedSession = new QObject;
    QTimer::singleShot(C1RetryTiming::delay, closedSession, [&] {
        cancelledRan = true;
    });
    delete closedSession;
    QTimer::singleShot(std::chrono::seconds(10), &app, &QCoreApplication::quit);
    app.exec();
    return retried && checkedEarly && !tooEarly && !cancelledRan ? 0 : 1;
}
