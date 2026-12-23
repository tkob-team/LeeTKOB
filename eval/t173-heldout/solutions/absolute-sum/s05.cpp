#include <cstdlib>
#include <iostream>
int main() {
    using std::abs;
    int n, total = 0, x;
    std::cin >> n;
    while (n--) {
        std::cin >> x;
        total += abs(x);
    }
    std::cout << total;
}
