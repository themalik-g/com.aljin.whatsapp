#define _GNU_SOURCE
#include <jni.h>
#include <fcntl.h>
#include <unistd.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#include <errno.h>
#include <signal.h>
#include <termios.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <sys/prctl.h>
#include <android/log.h>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "AlJinPTY", __VA_ARGS__)

static char **to_c_array(JNIEnv *env, jobjectArray arr) {
    if (!arr) {
        char **empty = calloc(1, sizeof(char *));
        return empty;
    }
    jsize len = (*env)->GetArrayLength(env, arr);
    char **out = calloc((size_t)len + 1, sizeof(char *));
    for (jsize i = 0; i < len; i++) {
        jstring s = (jstring)(*env)->GetObjectArrayElement(env, arr, i);
        if (s) {
            const char *utf = (*env)->GetStringUTFChars(env, s, NULL);
            out[i] = utf ? strdup(utf) : strdup("");
            if (utf) (*env)->ReleaseStringUTFChars(env, s, utf);
            (*env)->DeleteLocalRef(env, s);
        } else {
            out[i] = strdup("");
        }
    }
    out[len] = NULL;
    return out;
}

static void free_c_array(char **arr) {
    if (!arr) return;
    for (size_t i = 0; arr[i] != NULL; i++) free(arr[i]);
    free(arr);
}

JNIEXPORT jintArray JNICALL
Java_com_aljin_whatsapp_runtime_PtyBridge_createSubprocess(
        JNIEnv *env, jobject thiz,
        jstring jCmd, jstring jCwd,
        jobjectArray jArgv, jobjectArray jEnvp,
        jint rows, jint cols) {

    const char *cmd = (*env)->GetStringUTFChars(env, jCmd, NULL);
    const char *cwd = (*env)->GetStringUTFChars(env, jCwd, NULL);
    char **argv = to_c_array(env, jArgv);
    char **envp = to_c_array(env, jEnvp);

    int ptm = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (ptm < 0) {
        LOGE("open(/dev/ptmx) failed: %s", strerror(errno));
        (*env)->ReleaseStringUTFChars(env, jCmd, cmd);
        (*env)->ReleaseStringUTFChars(env, jCwd, cwd);
        free_c_array(argv);
        free_c_array(envp);
        return NULL;
    }

    if (grantpt(ptm) != 0 || unlockpt(ptm) != 0) {
        LOGE("grantpt/unlockpt failed: %s", strerror(errno));
        close(ptm);
        (*env)->ReleaseStringUTFChars(env, jCmd, cmd);
        (*env)->ReleaseStringUTFChars(env, jCwd, cwd);
        free_c_array(argv);
        free_c_array(envp);
        return NULL;
    }

    char pts_name[128];
    if (ptsname_r(ptm, pts_name, sizeof(pts_name)) != 0) {
        LOGE("ptsname_r failed: %s", strerror(errno));
        close(ptm);
        (*env)->ReleaseStringUTFChars(env, jCmd, cmd);
        (*env)->ReleaseStringUTFChars(env, jCwd, cwd);
        free_c_array(argv);
        free_c_array(envp);
        return NULL;
    }

    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = (unsigned short)(rows > 0 ? rows : 24);
    ws.ws_col = (unsigned short)(cols > 0 ? cols : 80);
    ioctl(ptm, TIOCSWINSZ, &ws);

    pid_t pid = fork();
    if (pid < 0) {
        LOGE("fork failed: %s", strerror(errno));
        close(ptm);
        (*env)->ReleaseStringUTFChars(env, jCmd, cmd);
        (*env)->ReleaseStringUTFChars(env, jCwd, cwd);
        free_c_array(argv);
        free_c_array(envp);
        return NULL;
    }

    if (pid == 0) {
        // Child process
        close(ptm);
        setsid();

        int pts = open(pts_name, O_RDWR);
        if (pts < 0) _exit(126);

        ioctl(pts, TIOCSCTTY, 0);

        struct termios tio;
        if (tcgetattr(pts, &tio) == 0) {
            tio.c_iflag |= ICRNL | IUTF8;
            tio.c_lflag |= ICANON | ECHO | ECHOE | ECHOK | ISIG | IEXTEN;
            tio.c_oflag |= OPOST | ONLCR;
            tcsetattr(pts, TCSANOW, &tio);
        }

        dup2(pts, STDIN_FILENO);
        dup2(pts, STDOUT_FILENO);
        dup2(pts, STDERR_FILENO);
        if (pts > STDERR_FILENO) close(pts);

        // Close inherited high FDs
        for (int fd = 3; fd < 256; fd++) close(fd);

        if (cwd && cwd[0]) chdir(cwd);
        prctl(PR_SET_PDEATHSIG, SIGTERM);

        execve(cmd, argv, envp);
        LOGE("execve(%s) failed: %s", cmd, strerror(errno));
        _exit(127);
    }

    (*env)->ReleaseStringUTFChars(env, jCmd, cmd);
    (*env)->ReleaseStringUTFChars(env, jCwd, cwd);
    free_c_array(argv);
    free_c_array(envp);

    jintArray res = (*env)->NewIntArray(env, 2);
    jint vals[2] = { (jint)pid, (jint)ptm };
    (*env)->SetIntArrayRegion(env, res, 0, 2, vals);
    return res;
}

JNIEXPORT void JNICALL
Java_com_aljin_whatsapp_runtime_PtyBridge_setPtyWindowSize(
        JNIEnv *env, jobject thiz, jint fd, jint rows, jint cols) {
    if (fd < 0) return;
    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = (unsigned short)(rows > 0 ? rows : 24);
    ws.ws_col = (unsigned short)(cols > 0 ? cols : 80);
    ioctl(fd, TIOCSWINSZ, &ws);
}

JNIEXPORT jint JNICALL
Java_com_aljin_whatsapp_runtime_PtyBridge_waitFor(
        JNIEnv *env, jobject thiz, jint pid) {
    int status = 0;
    if (waitpid((pid_t)pid, &status, 0) < 0) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return -1;
}

JNIEXPORT void JNICALL
Java_com_aljin_whatsapp_runtime_PtyBridge_killProcessGroup(
        JNIEnv *env, jobject thiz, jint pid, jint sig) {
    if (pid > 0) {
        kill(-pid, sig);
        kill(pid, sig);
    }
}

JNIEXPORT void JNICALL
Java_com_aljin_whatsapp_runtime_PtyBridge_closeFd(
        JNIEnv *env, jobject thiz, jint fd) {
    if (fd >= 0) close(fd);
}
