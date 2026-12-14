#include "c1frameprogress.h"
#include <cassert>

int main() {
    C1FrameProgress frames;
    assert(!frames.advanced(1));
    frames.rendered(false, false, 0);
    assert(frames.advanced(2));
    frames.rendered(false, false, 0);
    assert(!frames.advanced(3));
    frames.rendered(false, false, 1);
    assert(!frames.advanced(2));
    assert(frames.advanced(4));
    frames.rendered(true, false, 0);
    assert(!frames.advanced(5));
    frames.rendered(true, true, 0);
    assert(frames.advanced(6));
}
