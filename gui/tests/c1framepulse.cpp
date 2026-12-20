#include "c1framepulse.h"
#include <QCoreApplication>
#include <cassert>

int main(int argc, char **argv) {
    QCoreApplication app(argc, argv);
    C1FrameProgress frames;
    QAtomicInteger<qint64> swap{0};
    QUdpSocket receiver;
    if (!receiver.bind(QHostAddress::LocalHost, 0)) return 1;
    const QByteArray nonce("0123456789abcdef0123456789abcdef");
    qputenv("C1_PS5_PULSE", QByteArray::number(receiver.localPort()) + ':' + nonce);
    installC1Pulse(&app, frames, swap);
    int received = 0;
    QObject::connect(&receiver, &QUdpSocket::readyRead, [&] {
        while (receiver.hasPendingDatagrams()) {
            QByteArray msg(64, 0);
            msg.resize(receiver.readDatagram(msg.data(), msg.size()));
            assert(msg == nonce + (received == 0 ? "S" : received == 1 ? "F" : "E4"));
            ++received;
            frames.rendered(false, false, 77); // repeated signature after first swap
            swap.fetchAndAddRelaxed(1);
        }
    });
    QTimer::singleShot(1200, &app, [] { c1ReportQuit(4); c1ReportQuit(100); });
    QTimer::singleShot(1600, &app, &QCoreApplication::quit);
    app.exec();
    return received == 3 ? 0 : 2;
}
