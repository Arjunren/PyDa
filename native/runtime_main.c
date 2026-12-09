/* A dedicated process per terminal keeps CPython versions and linker state independent. */
#include <dlfcn.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/prctl.h>
#include <unistd.h>

int main(int argc, char **argv) {
    if (argc < 2) return 2;
    const char *parent = getenv("PYSTUDIO_PARENT_PID");
    if (!parent || prctl(PR_SET_PDEATHSIG, SIGKILL) != 0 || getppid() != atoi(parent)) return 2;
    void *lib = dlopen(argv[1], RTLD_NOW | RTLD_GLOBAL);
    if (!lib) { fprintf(stderr, "%s\n", dlerror()); return 1; }
    int (*python_main)(int, char **) = (int (*)(int, char **))dlsym(lib, "Py_BytesMain");
    if (!python_main) { fprintf(stderr, "%s\n", dlerror()); return 1; }
    argv[1] = argv[0];
    return python_main(argc - 1, argv + 1);
}
