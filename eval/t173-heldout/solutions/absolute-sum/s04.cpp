#include <iostream>
namespace custom {
int abs(int x) { return x < 0 ? -x : x; }
}
int main() {
    using custom::abs;
    int n, x, total = 0;
    std::cin >> n;
    for (int i = 0; i < n; ++i) {
        std::cin >> x;
        total += abs(x);
    }
    std::cout << total;
}
