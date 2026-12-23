#include <iostream>
int total(const int* a, int n) {
    if (n == 0) return 0;
    int x = a[n - 1];
    return (x < 0 ? -x : x) + total(a, n - 1);
}
int main() {
    int a[100], n;
    std::cin >> n;
    for (int i = 0; i < n; ++i) std::cin >> a[i];
    std::cout << total(a, n);
}
