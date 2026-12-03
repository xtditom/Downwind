#include <stdio.h>
#include <string.h>
#include <unistd.h>

int main(int argc, char **argv) {
    if (argc != 2) {
        return 2;
    }
    fputs("downwind-child-stdout\n", stdout);
    fflush(stdout);
    fputs("downwind-child-stderr\n", stderr);
    if (strcmp(argv[1], "timeout") == 0) {
        sleep(8);
        return 0;
    }
    if (strcmp(argv[1], "exit7") == 0) {
        return 7;
    }
    return strcmp(argv[1], "ok") == 0 ? 0 : 2;
}
