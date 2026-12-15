#pragma once
#include "c1frameprogress.h"
#include <QAtomicInteger>
#include <QUdpSocket>
#include <QTimer>

// The supervisor receives a bounded protocol code only. Never forward server strings.
inline void c1ReportQuit(unsigned reason)
{
    const auto endpoint = qgetenv("C1_PS5_PULSE").split(':');
    if (endpoint.size() != 2 || endpoint[0].toUShort() < 1024 || reason > 99 ||
        endpoint[1].size() != 32 || QByteArray::fromHex(endpoint[1]).toHex() != endpoint[1])
        return;
    QUdpSocket socket;
    socket.writeDatagram(endpoint[1] + 'E' + QByteArray::number(reason),
                         QHostAddress::LocalHost, endpoint[0].toUShort());
}

inline void installC1Pulse(QObject *owner, C1FrameProgress &frames, const QAtomicInteger<qint64> &swap)
{
    // Opt in per child. No account or PS5 identifiers leave the process.
    const auto endpoint = qgetenv("C1_PS5_PULSE").split(':');
    if (endpoint.size() == 2 && endpoint[0].toUShort() >= 1024 &&
        endpoint[1].size() == 32 && QByteArray::fromHex(endpoint[1]).toHex() == endpoint[1]) {
        auto *socket = new QUdpSocket(owner);
        auto *timer = new QTimer(owner);
        const auto port = endpoint[0].toUShort();
        const auto nonce = endpoint[1];
        socket->writeDatagram(nonce + 'S', QHostAddress::LocalHost, port);
        QObject::connect(timer, &QTimer::timeout, owner, [&frames, &swap, socket, port, nonce]() {
            if (frames.advanced(swap.loadAcquire()))
                socket->writeDatagram(nonce + 'F', QHostAddress::LocalHost, port);
        });
        timer->start(500);
    }
}
