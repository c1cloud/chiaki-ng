#include "c1retrytiming.h"
#include <cassert>
#include <type_traits>

int main()
{
    static_assert(std::is_same_v<decltype(C1RetryTiming::delay),
                                const std::chrono::milliseconds>);
    // A failed connection should wait several seconds, not hammer the console
    // thousands of times during the same 20-second connection attempt.
    assert(C1RetryTiming::delay >= std::chrono::seconds(6));
    assert(C1RetryTiming::delay < std::chrono::seconds(7));
    assert(C1RetryTiming::window == std::chrono::seconds(20));
    assert(C1RetryTiming::delay * 3 <= C1RetryTiming::window);
}
