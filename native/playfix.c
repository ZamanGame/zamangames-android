/* Play! (PS2) libretro core fix. The core expects JNI_OnLoad (only in the Play! app) to give it the JavaVM.
 * In a libretro build nobody does, so Framework::CJavaVM::m_vm stays null and the PS2 VM thread dies with SIGSEGV
 * in AttachCurrentThread right after the game starts. We hand it the VM before the core runs.
 * Own code, no third-party source. Build: scripts/build-playfix.sh */
#include <jni.h>
#include <dlfcn.h>

JNIEXPORT jint JNICALL Java_com_sanasoftware_zamangames_PlayFix_setVm(JNIEnv* env, jclass cls, jstring path) {
    JavaVM* vm = 0;
    if ((*env)->GetJavaVM(env, &vm) != JNI_OK || !vm) return -3;
    const char* p = (*env)->GetStringUTFChars(env, path, 0);
    if (!p) return -4;
    void* h = dlopen(p, RTLD_NOW | RTLD_LOCAL);
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (!h) return -1;
    void (*setvm)(JavaVM*) = (void (*)(JavaVM*)) dlsym(h, "_ZN9Framework7CJavaVM9SetJavaVMEP7_JavaVM");
    if (!setvm) return -2;
    setvm(vm);
    return 0;
}

/* ---- native crash recorder ----
 * Android gives this app no tombstone for the player process (it reports SIGNALED with an empty description), so we record the crash ourselves:
 * signal, fault address, thread name, registers, and a frame-pointer backtrace with every address turned into "library+offset" from /proc/self/maps.
 * Only async-signal-safe calls (open/read/write/close, no malloc, no stdio). Afterwards the previous handler runs, so the normal crash still happens. */
#include <signal.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <stdint.h>
#include <sys/prctl.h>
#include <ucontext.h>

static char g_path[256];
static int g_fd = -1;
static int g_pipe[2] = {-1, -1};
static struct sigaction g_old[32];
static volatile int g_in = 0;
static volatile int g_destroying = 0;   /* set when the player starts tearing down: from then on a crash is recorded whatever library it is in */
static char g_stack[16384];

static void put(const char* s) { size_t n = 0; while (s[n]) n++; if (g_fd >= 0) (void)!write(g_fd, s, n); }
static void put_hex(uint64_t v) {
    char b[19]; b[0] = '0'; b[1] = 'x'; int i = 17;
    for (int k = 0; k < 16; k++) { b[2 + 15 - k] = "0123456789abcdef"[v & 15]; v >>= 4; }
    b[18] = 0; (void)i; put(b);
}
static void put_dec(long v) {
    char b[24]; int i = 23; b[i] = 0; int neg = v < 0; if (neg) v = -v;
    do { b[--i] = '0' + (v % 10); v /= 10; } while (v && i > 1);
    if (neg) b[--i] = '-'; put(b + i);
}
/* reads 8 bytes at p without risking a second fault: the kernel refuses to copy bad memory into the pipe and says EFAULT */
static int safe_read8(uint64_t p, uint64_t* out) {
    if (g_pipe[1] < 0 || p < 0x10000) return 0;
    if (write(g_pipe[1], (const void*)p, 8) != 8) return 0;
    return read(g_pipe[0], out, 8) == 8;
}
static char g_maps[65536];
static uint64_t hexv(const char** pp) { const char* q = *pp; uint64_t v = 0; while ((*q >= '0' && *q <= '9') || ((*q | 32) >= 'a' && (*q | 32) <= 'f')) { v = v * 16 + (uint64_t)((*q <= '9') ? *q - '0' : (*q | 32) - 'a' + 10); q++; } *pp = q; return v; }
/* path of the file mapped at address a (pointer into g_maps, or 0) and the offset of a inside that file */
static const char* find_path(uint64_t a, uint64_t* offout) {
    int fd = open("/proc/self/maps", O_RDONLY);
    if (fd < 0) return 0;
    ssize_t n = read(fd, g_maps, sizeof(g_maps) - 1); close(fd);
    if (n <= 0) return 0; g_maps[n] = 0;
    char* p = g_maps;
    while (*p) {
        char* e = p; while (*e && *e != '\n') e++;
        char save = *e; *e = 0;
        const char* q = p; uint64_t lo = hexv(&q); if (*q == '-') q++; uint64_t hi = hexv(&q);
        if (a >= lo && a < hi) {
            while (*q == ' ') q++; while (*q && *q != ' ') q++; while (*q == ' ') q++;   /* perms */
            uint64_t off = hexv(&q); while (*q == ' ') q++;
            while (*q && *q != ' ') q++; while (*q == ' ') q++;   /* dev */
            while (*q && *q != ' ') q++; while (*q == ' ') q++;   /* inode */
            *offout = a - lo + off; return q;
        }
        *e = save; if (!*e) break; p = e + 1;
    }
    return 0;
}
static int starts(const char* s, const char* pre) { while (*pre) { if (*s++ != *pre++) return 0; } return 1; }
static int has_so(const char* s) { for (; *s; s++) if (s[0] == '.' && s[1] == 's' && s[2] == 'o') return 1; return 0; }
/* true when the faulting code is inside an app-side native library (a core, the libretro frontend...), not ART's own compiled code, which uses SIGSEGV for ordinary null checks */
static int pc_is_app_native(uint64_t pc) {
    uint64_t off; const char* path = find_path(pc, &off);
    return path && has_so(path) && !starts(path, "/apex/") && !starts(path, "/system/");   /* /vendor is kept: GPU driver crashes matter */
}
static void put_addr(uint64_t a) {
    put_hex(a);
    uint64_t off; const char* path = find_path(a, &off);
    if (path) { put(" "); put(path); put(" +"); put_hex(off); }
}

static void on_crash(int sig, siginfo_t* si, void* uc_) {
    if (!g_in && g_path[0] && si && (g_destroying || pc_is_app_native(((ucontext_t*)uc_)->uc_mcontext.pc) || pc_is_app_native(((ucontext_t*)uc_)->uc_mcontext.regs[30]))) {
        g_in = 1;
        g_fd = open(g_path, O_WRONLY | O_CREAT | O_APPEND, 0600);
        if (g_fd >= 0) {
            ucontext_t* uc = (ucontext_t*)uc_;
            char name[20] = {0}; prctl(PR_GET_NAME, (unsigned long)name, 0, 0, 0);
            put("signal "); put_dec(sig); put(" code "); put_dec(si ? si->si_code : -1); put(" fault_addr "); put_hex(si ? (uint64_t)si->si_addr : 0);
            put(" thread "); put_dec((long)gettid()); put(" "); put(name); put("\n");
            uint64_t pc = uc->uc_mcontext.pc, lr = uc->uc_mcontext.regs[30], sp = uc->uc_mcontext.sp, fp = uc->uc_mcontext.regs[29];
            put("pc "); put_addr(pc); put("\nlr "); put_addr(lr); put("\nsp "); put_hex(sp); put("\n");
            for (int i = 0; i < 31; i++) { put("x"); put_dec(i); put("="); put_hex(uc->uc_mcontext.regs[i]); put(i % 4 == 3 ? "\n" : " "); }
            put("\n");
            /* frame-pointer chain */
            for (int i = 0; i < 24 && fp > 0x10000 && (fp & 7) == 0; i++) {
                uint64_t next = 0, ret = 0;
                if (!safe_read8(fp, &next) || !safe_read8(fp + 8, &ret)) break;
                put("bt"); put_dec(i); put(" "); put_addr(ret); put("\n");
                if (next <= fp) break; fp = next;
            }
            /* a few words from the top of the stack, as addresses, in case frame pointers are missing */
            for (int i = 0; i < 48; i++) {
                uint64_t w = 0; if (!safe_read8(sp + 8 * i, &w)) break;
                if (w > 0x7000000000ULL && w < 0x8000000000000ULL) { put("st"); put_dec(i); put(" "); put_addr(w); put("\n"); }
            }
            put("--\n");
            close(g_fd); g_fd = -1;
        }
    }
    struct sigaction* o = (sig > 0 && sig < 32) ? &g_old[sig] : 0;
    if (o && (o->sa_flags & SA_SIGINFO) && o->sa_sigaction) { o->sa_sigaction(sig, si, uc_); return; }
    if (o && !(o->sa_flags & SA_SIGINFO) && o->sa_handler != SIG_DFL && o->sa_handler != SIG_IGN && o->sa_handler) { o->sa_handler(sig); return; }
    signal(sig, SIG_DFL);   /* returning re-runs the faulting instruction, which now kills the process the normal way */
}

JNIEXPORT void JNICALL Java_com_sanasoftware_zamangames_PlayFix_setDestroying(JNIEnv* env, jclass cls) { g_destroying = 1; }

JNIEXPORT jint JNICALL Java_com_sanasoftware_zamangames_PlayFix_installCrashRecorder(JNIEnv* env, jclass cls, jstring path) {
    const char* p = (*env)->GetStringUTFChars(env, path, 0);
    if (!p) return -1;
    size_t n = 0; while (p[n] && n < sizeof(g_path) - 1) { g_path[n] = p[n]; n++; } g_path[n] = 0;
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (g_pipe[0] < 0 && pipe(g_pipe) != 0) { g_pipe[0] = g_pipe[1] = -1; }
    stack_t ss; ss.ss_sp = g_stack; ss.ss_size = sizeof(g_stack); ss.ss_flags = 0; sigaltstack(&ss, 0);
    struct sigaction sa; memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = on_crash; sa.sa_flags = SA_SIGINFO | SA_ONSTACK; sigemptyset(&sa.sa_mask);
    int sigs[] = {SIGSEGV, SIGBUS, SIGABRT, SIGILL, SIGFPE};
    int done = 0;
    for (int i = 0; i < 5; i++) { if (sigaction(sigs[i], &sa, &g_old[sigs[i]]) == 0) done++; }
    return done;
}
