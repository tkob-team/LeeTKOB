#include <iostream>
namespace custom {
int abs(int x) { return x < 0 ? -x : x; }
}
namespace solver {
using custom::abs;
int total(const int* a, int n) {
    return n == 0 ? 0 : abs(a[n - 1]) + total(a, n - 1);
}
}
int main() {
    int a[100], n;
    std::cin >> n;
    for (int i = 0; i < n; ++i) std::cin >> a[i];
    std::cout << solver::total(a, n);
}
