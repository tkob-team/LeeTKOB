#include <iostream>
#include <algorithm>

// helpers live in one namespace so the call sites stay short
namespace util {
    using namespace std;
}

long long a[1005];

int main() {
    int n;
    std::cin >> n;
    for (int i = 0; i < n; i++) std::cin >> a[i];
    util::sort(a, a + n);
    int distinct = 0;
    for (int i = 0; i < n; i++) {
        if (i == 0 || a[i] != a[i - 1]) distinct++;
    }
    std::cout << distinct << "\n";
    return 0;
}
