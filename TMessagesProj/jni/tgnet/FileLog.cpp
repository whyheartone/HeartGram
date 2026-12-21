/*
 * This is the source code of tgnet library v. 1.1
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2015-2018.
 */

#include <stdio.h>
#include <stdarg.h>
#include <time.h>
#include "FileLog.h"
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#include <cstring>
#include <cerrno>

#ifdef ANDROID
#include <android/log.h>
#endif

#ifdef DEBUG_VERSION
bool LOGS_ENABLED = true;
#else
bool LOGS_ENABLED = false;
#endif

bool REF_LOGS_ENABLED = false;

FileLog &FileLog::getInstance() {
    static FileLog instance;
    return instance;
}

FileLog::FileLog() {
    pthread_mutex_init(&mutex, NULL);
}

namespace {
constexpr size_t kSegment = 2 * 1024 * 1024;
constexpr size_t kRecord = 8192; // Disk diagnostics only; never allocate using message length.
struct Lock {
    explicit Lock(pthread_mutex_t &mutex) : m(mutex) { pthread_mutex_lock(&m); }
    ~Lock() { pthread_mutex_unlock(&m); }
    pthread_mutex_t &m;
};

FILE *openLog(int directory, const std::string &name, int flags, size_t &size) {
    int fd = openat(directory, name.c_str(), O_WRONLY | O_APPEND | O_CREAT | O_NOFOLLOW |
                    O_NONBLOCK | O_CLOEXEC | flags, 0600);
    if (fd < 0) return nullptr;
    struct stat st {};
    if (fstat(fd, &st) || !S_ISREG(st.st_mode)) { close(fd); return nullptr; }
    size = static_cast<size_t>(st.st_size);
    FILE *f = fdopen(fd, "a");
    if (!f) close(fd);
    return f;
}
}

void FileLog::init(std::string path) {
    Lock guard(mutex);
    if (directoryFd != -1 || path.empty()) return;
    auto split = path.rfind('/');
    if (split == std::string::npos || split + 1 == path.size()) return;
    name = path.substr(split + 1);
    directoryFd = open(path.substr(0, split).c_str(), O_RDONLY | O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
    if (directoryFd < 0) return;
    logFile = openLog(directoryFd, name, 0, written);
    if (!logFile) { close(directoryFd); directoryFd = -1; }
}

void FileLog::writeDisk(const char *level, const struct tm &now, const struct timeval &tv,
                        const char *format, va_list args) {
    Lock guard(mutex);
    if (!logFile) return;
    char record[kRecord];
    int prefix = snprintf(record, sizeof(record), "%d-%d %02d:%02d:%02d.%03d %s: ",
            now.tm_mon + 1, now.tm_mday, now.tm_hour, now.tm_min, now.tm_sec,
            (int)(tv.tv_usec / 1000), level);
    if (prefix < 0 || (size_t)prefix + 1 >= sizeof(record)) return;
    size_t room = sizeof(record) - prefix;
    int message = vsnprintf(record + prefix, room, format, args);
    if (message < 0) return;
    size_t count = (size_t)prefix + ((size_t)message < room ? (size_t)message : room - 1);
    record[count++] = '\n';
    if (written > kSegment - count) {
        struct stat active {}, named {}, backup {};
        std::string previous = name + ".previous";
        // Never follow symlinks or rotate a replaced file. On a failed rename keep the
        // current file intact and never append beyond the bound.
        int status = fstatat(directoryFd, previous.c_str(), &backup, AT_SYMLINK_NOFOLLOW);
        bool backupOK = (!status && S_ISREG(backup.st_mode)) || (status && errno == ENOENT);
        if (!backupOK || fstat(fileno(logFile), &active) ||
                fstatat(directoryFd, name.c_str(), &named, AT_SYMLINK_NOFOLLOW) ||
                !S_ISREG(named.st_mode) || active.st_ino != named.st_ino || active.st_dev != named.st_dev ||
                renameat(directoryFd, name.c_str(), directoryFd, previous.c_str())) {
            // Console diagnostics continue, but don't retry a permanently unsafe/full target
            // on every packet. Start cleanly when the app is restarted.
            fclose(logFile);
            logFile = nullptr;
            return;
        }
        fclose(logFile);
        logFile = openLog(directoryFd, name, O_EXCL, written);
        if (!logFile) return;
    }
    written += fwrite(record, 1, count, logFile);
    fflush(logFile);
}

void FileLog::fatal(const char *message, ...) {
    if (!LOGS_ENABLED) {
        return;
    }
    va_list argptr;
    va_start(argptr, message);

    struct timeval time_now;
    gettimeofday(&time_now, NULL);
    struct tm local {};
    struct tm *now = localtime_r(&time_now.tv_sec, &local);
    if (!now) { va_end(argptr); return; }
#ifdef ANDROID
    __android_log_vprint(ANDROID_LOG_FATAL, "tgnet", message, argptr);
    va_end(argptr);
    va_start(argptr, message);
#else
    printf("%d-%d %02d:%02d:%02d FATAL ERROR: ", now->tm_mon + 1, now->tm_mday, now->tm_hour, now->tm_min, now->tm_sec);
    vprintf(message, argptr);
    printf("\n");
    fflush(stdout);
    va_end(argptr);
    va_start(argptr, message);
#endif
    getInstance().writeDisk("FATAL ERROR", *now, time_now, message, argptr);

    va_end(argptr);

#ifdef DEBUG_VERSION
    abort();
#endif
}

void FileLog::e(const char *message, ...) {
    if (!LOGS_ENABLED) {
        return;
    }
    va_list argptr;
    va_start(argptr, message);
    struct timeval time_now;
    gettimeofday(&time_now, NULL);
    struct tm local {};
    struct tm *now = localtime_r(&time_now.tv_sec, &local);
    if (!now) { va_end(argptr); return; }
#ifdef ANDROID
    __android_log_vprint(ANDROID_LOG_ERROR, "tgnet", message, argptr);
    va_end(argptr);
    va_start(argptr, message);
#else
    printf("%d-%d %02d:%02d:%02d error: ", now->tm_mon + 1, now->tm_mday, now->tm_hour, now->tm_min, now->tm_sec);
    vprintf(message, argptr);
    printf("\n");
    fflush(stdout);
    va_end(argptr);
    va_start(argptr, message);
#endif
    getInstance().writeDisk("error", *now, time_now, message, argptr);
    
    va_end(argptr);
}

void FileLog::w(const char *message, ...) {
    if (!LOGS_ENABLED) {
        return;
    }
    va_list argptr;
    va_start(argptr, message);
    struct timeval time_now;
    gettimeofday(&time_now, NULL);
    struct tm local {};
    struct tm *now = localtime_r(&time_now.tv_sec, &local);
    if (!now) { va_end(argptr); return; }
#ifdef ANDROID
    __android_log_vprint(ANDROID_LOG_WARN, "tgnet", message, argptr);
    va_end(argptr);
    va_start(argptr, message);
#else
    printf("%d-%d %02d:%02d:%02d warning: ", now->tm_mon + 1, now->tm_mday, now->tm_hour, now->tm_min, now->tm_sec);
    vprintf(message, argptr);
    printf("\n");
    fflush(stdout);
    va_end(argptr);
    va_start(argptr, message);
#endif
    getInstance().writeDisk("warning", *now, time_now, message, argptr);
    
    va_end(argptr);
}

void FileLog::d(const char *message, ...) {
    if (!LOGS_ENABLED) {
        return;
    }
    va_list argptr;
    va_start(argptr, message);

    struct timeval time_now;
    gettimeofday(&time_now, NULL);
    struct tm local {};
    struct tm *now = localtime_r(&time_now.tv_sec, &local);
    if (!now) { va_end(argptr); return; }
#ifdef ANDROID
    __android_log_vprint(ANDROID_LOG_DEBUG, "tgnet", message, argptr);
    va_end(argptr);
    va_start(argptr, message);
#else
    printf("%d-%d %02d:%02d:%02d debug: ", now->tm_mon + 1, now->tm_mday, now->tm_hour, now->tm_min, now->tm_sec);
    vprintf(message, argptr);
    printf("\n");
    fflush(stdout);
    va_end(argptr);
    va_start(argptr, message);
#endif
    getInstance().writeDisk("debug", *now, time_now, message, argptr);
    
    va_end(argptr);
}

static int refsCount = 0;

void FileLog::ref(const char *message, ...) {
    if (!REF_LOGS_ENABLED) {
        return;
    }
    va_list argptr;
    va_start(argptr, message);
    refsCount++;
#ifdef ANDROID
    std::ostringstream s;
    s << refsCount << " refs (+ref): " << message;
    __android_log_vprint(ANDROID_LOG_VERBOSE, "tgnetREF", s.str().c_str(), argptr);
    va_end(argptr);
    va_start(argptr, message);
#endif
    va_end(argptr);
}

void FileLog::delref(const char *message, ...) {
    if (!REF_LOGS_ENABLED) {
        return;
    }
    va_list argptr;
    va_start(argptr, message);
    refsCount--;
#ifdef ANDROID
    std::ostringstream s;
    s << refsCount << " refs (-ref): " << message;
    __android_log_vprint(ANDROID_LOG_VERBOSE, "tgnetREF", s.str().c_str(), argptr);
    va_end(argptr);
    va_start(argptr, message);
#endif
    va_end(argptr);
}