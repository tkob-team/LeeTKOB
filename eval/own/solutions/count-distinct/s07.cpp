#include <iostream>
#include <algorithm>

#define LIB std::
#define ARRANGE sort

long long a[1005];

int main() {
    int n;
    std::cin >> n;
    for (int i = 0; i < n; i++) std::cin >> a[i];
    LIB ARRANGE(a, a + n);
    int distinct = 0;
    for (int i = 0; i < n; i++) {
        if (i == 0 || a[i] != a[i - 1]) distinct++;
    }
    std::cout << distinct << "\n";
    return 0;
}
