#include <cstdlib>
#include <iostream>
int total(const int* a, int n) {
    return n == 0 ? 0 : std::abs(a[n - 1]) + total(a, n - 1);
}
int main() {
    int a[100], n;
    std::cin >> n;
    for (int i = 0; i < n; ++i) std::cin >> a[i];
    std::cout << total(a, n);
}
