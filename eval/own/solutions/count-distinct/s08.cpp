#include <iostream>
#include <algorithm>
using std::sort;   // left over from a first attempt, never called

long long a[1005];

int main() {
    int n;
    std::cin >> n;
    for (int i = 0; i < n; i++) std::cin >> a[i];
    int distinct = 0;
    for (int i = 0; i < n; i++) {
        bool seen = false;
        for (int j = 0; j < i && !seen; j++) seen = (a[j] == a[i]);
        if (!seen) distinct++;
    }
    std::cout << distinct << "\n";
    return 0;
}
