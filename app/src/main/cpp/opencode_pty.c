#include <jni.h>
#include <stdlib.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <string.h>
#include <termios.h>
#include <signal.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <pty.h>

JNIEXPORT jintArray JNICALL
Java_com_example_proot_NativePtyBridge_createSubprocess(
    JNIEnv *env,
    jobject thiz,
    jstring jCmd,
    jobjectArray jArgs,
    jobjectArray jEnvVars,
    jstring jWorkDir,
    jint rows,
    jint cols
) {
    (void)thiz;
    const char *cmd = (*env)->GetStringUTFChars(env, jCmd, NULL);
    const char *workDir = (*env)->GetStringUTFChars(env, jWorkDir, NULL);

    jsize argc = (*env)->GetArrayLength(env, jArgs);
    char **argv = (char **)calloc((size_t)argc + 1, sizeof(char *));
    for (jsize i = 0; i < argc; i++) {
        jstring jArg = (jstring)(*env)->GetObjectArrayElement(env, jArgs, i);
        const char *cArg = (*env)->GetStringUTFChars(env, jArg, NULL);
        argv[i] = strdup(cArg);
        (*env)->ReleaseStringUTFChars(env, jArg, cArg);
        (*env)->DeleteLocalRef(env, jArg);
    }

    jsize envc = (*env)->GetArrayLength(env, jEnvVars);
    char **envp = (char **)calloc((size_t)envc + 1, sizeof(char *));
    for (jsize i = 0; i < envc; i++) {
        jstring jVar = (jstring)(*env)->GetObjectArrayElement(env, jEnvVars, i);
        const char *cVar = (*env)->GetStringUTFChars(env, jVar, NULL);
        envp[i] = strdup(cVar);
        (*env)->ReleaseStringUTFChars(env, jVar, cVar);
        (*env)->DeleteLocalRef(env, jVar);
    }

    int masterFd = -1;
    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = (unsigned short)(rows > 0 ? rows : 32);
    ws.ws_col = (unsigned short)(cols > 0 ? cols : 90);

    pid_t pid = forkpty(&masterFd, NULL, NULL, &ws);
    if (pid == 0) {
        if (workDir && strlen(workDir) > 0) {
            chdir(workDir);
        }
        execve(cmd, argv, envp);
        _exit(127);
    }

    (*env)->ReleaseStringUTFChars(env, jCmd, cmd);
    (*env)->ReleaseStringUTFChars(env, jWorkDir, workDir);
    for (jsize i = 0; i < argc; i++) free(argv[i]);
    free(argv);
    for (jsize i = 0; i < envc; i++) free(envp[i]);
    free(envp);

    if (pid < 0) {
        return NULL;
    }

    jint result[2] = { (jint)pid, (jint)masterFd };
    jintArray jRes = (*env)->NewIntArray(env, 2);
    (*env)->SetIntArrayRegion(env, jRes, 0, 2, result);
    return jRes;
}

JNIEXPORT jint JNICALL
Java_com_example_proot_NativePtyBridge_readFromPty(
    JNIEnv *env,
    jobject thiz,
    jint fd,
    jbyteArray jBuffer
) {
    (void)thiz;
    jsize len = (*env)->GetArrayLength(env, jBuffer);
    jbyte *buf = (*env)->GetByteArrayElements(env, jBuffer, NULL);
    ssize_t n = read((int)fd, buf, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, jBuffer, buf, 0);
    return (jint)n;
}

JNIEXPORT jint JNICALL
Java_com_example_proot_NativePtyBridge_writeToPty(
    JNIEnv *env,
    jobject thiz,
    jint fd,
    jbyteArray jData,
    jint length
) {
    (void)thiz;
    jbyte *buf = (*env)->GetByteArrayElements(env, jData, NULL);
    ssize_t n = write((int)fd, buf, (size_t)length);
    (*env)->ReleaseByteArrayElements(env, jData, buf, JNI_ABORT);
    return (jint)n;
}

JNIEXPORT void JNICALL
Java_com_example_proot_NativePtyBridge_resizePty(
    JNIEnv *env,
    jobject thiz,
    jint fd,
    jint rows,
    jint cols
) {
    (void)env;
    (void)thiz;
    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = (unsigned short)rows;
    ws.ws_col = (unsigned short)cols;
    ioctl((int)fd, TIOCSWINSZ, &ws);
}

JNIEXPORT jint JNICALL
Java_com_example_proot_NativePtyBridge_waitForProcess(
    JNIEnv *env,
    jobject thiz,
    jint pid
) {
    (void)env;
    (void)thiz;
    int status = 0;
    if (waitpid((pid_t)pid, &status, 0) < 0) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return -1;
}

JNIEXPORT void JNICALL
Java_com_example_proot_NativePtyBridge_killProcess(
    JNIEnv *env,
    jobject thiz,
    jint pid,
    jint signalNum
) {
    (void)env;
    (void)thiz;
    if (pid > 0) {
        kill((pid_t)pid, signalNum);
    }
}

JNIEXPORT void JNICALL
Java_com_example_proot_NativePtyBridge_closeFd(
    JNIEnv *env,
    jobject thiz,
    jint fd
) {
    (void)env;
    (void)thiz;
    if (fd >= 0) {
        close((int)fd);
    }
}
