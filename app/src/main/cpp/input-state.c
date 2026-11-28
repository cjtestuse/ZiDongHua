/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
#include <jni.h>
#include <fcntl.h>
#include <linux/input.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>
#include <errno.h>
#include <stdio.h>

enum { MAX_SLOTS = 32, STATE_HEADER = 4 };

static jintArray state_failure(JNIEnv *env, const char *stage, int error) {
    jclass type = (*env)->FindClass(env, "java/io/IOException");
    char message[80];
    snprintf(message, sizeof(message), "%s:%s:%d",
        error == EACCES || error == EPERM ? "INPUT_PERMISSION" : "INPUT_STATE", stage, error);
    if (type != NULL) (*env)->ThrowNew(env, type, message);
    return NULL;
}

static int read_slots(int fd, int count, int code, jint *values, int offset) {
    __s32 query[MAX_SLOTS + 1] = {0};
    query[0] = code;
    if (ioctl(fd, EVIOCGMTSLOTS((count + 1) * sizeof(query[0])), query) < 0) return 0;
    for (int i = 0; i < count; ++i) values[STATE_HEADER + i * 3 + offset] = query[i + 1];
    return 1;
}

static int has_bit(const unsigned char *bits, int code) {
    return (bits[code / 8] & (1U << (code % 8))) != 0;
}

/* Header: protocol (A=0/B=1), selected slot, slot count, contact state known. */
static int read_touch_state(int fd, jint *values, const char **stage) {
    unsigned char axes[ABS_MAX / 8 + 1] = {0};
    *stage = "ABS_BITS";
    if (ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(axes)), axes) < 0) return 0;
    if (has_bit(axes, ABS_MT_SLOT)) {
        struct input_absinfo slot = {0};
        *stage = "SLOT_QUERY";
        if (ioctl(fd, EVIOCGABS(ABS_MT_SLOT), &slot) < 0) return 0;
        *stage = "SLOT_RANGE";
        if (slot.minimum != 0 || slot.maximum < 0 || slot.maximum >= MAX_SLOTS ||
            slot.value < 0 || slot.value > slot.maximum) { errno = EINVAL; return 0; }
        values[0] = 1;
        values[1] = slot.value;
        values[2] = slot.maximum + 1;
        values[3] = 1;
        *stage = "MT_QUERY";
        if (!read_slots(fd, values[2], ABS_MT_POSITION_X, values, 0) ||
            !read_slots(fd, values[2], ABS_MT_POSITION_Y, values, 1) ||
            !read_slots(fd, values[2], ABS_MT_TRACKING_ID, values, 2)) return 0;
        return 1;
    }

    // Stateless type A has no EVIOCGMTSLOTS state, even when EVIOCGABS(SLOT)
    // succeeds with zero-filled metadata. Use the advertised capability bits.
    values[0] = 0;
    values[1] = 0;
    values[2] = 1;
    values[3] = 0;
    values[STATE_HEADER + 2] = -1;
    unsigned char keys[KEY_MAX / 8 + 1] = {0};
    *stage = "KEY_BITS";
    if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(keys)), keys) < 0) return 0;
    if (has_bit(keys, BTN_TOUCH)) {
        memset(keys, 0, sizeof(keys));
        *stage = "KEY_STATE";
        if (ioctl(fd, EVIOCGKEY(sizeof(keys)), keys) < 0) return 0;
        values[3] = 1;
        values[STATE_HEADER + 2] = has_bit(keys, BTN_TOUCH) ? 0 : -1;
    } else if (has_bit(axes, ABS_PRESSURE)) {
        struct input_absinfo pressure = {0};
        *stage = "PRESSURE_QUERY";
        if (ioctl(fd, EVIOCGABS(ABS_PRESSURE), &pressure) < 0) return 0;
        values[3] = 1;
        values[STATE_HEADER + 2] = pressure.value > 0 ? 0 : -1;
    }
    // If neither retained signal exists, discard contacts until a clear release
    // boundary rather than inventing a DOWN in the middle of an existing gesture.
    return 1;
}

/* Read state only. Never grab, consume or inject events. */
JNIEXPORT jintArray JNICALL
Java_com_xm_zidonghua_recording_shizuku_RawTouchStateReader_readSlotStateNative(
    JNIEnv *env, jobject receiver, jstring device_path) {
    (void)receiver;
    if (getuid() != 2000 || device_path == NULL) return NULL;
    const char *path = (*env)->GetStringUTFChars(env, device_path, NULL);
    if (path == NULL) return NULL;
    const char *prefix = "/dev/input/event";
    int valid = strncmp(path, prefix, strlen(prefix)) == 0 && path[strlen(prefix)] != '\0';
    if (valid) for (const char *p = path + strlen(prefix); *p; ++p) {
        if (*p < '0' || *p > '9') { valid = 0; break; }
    }
    int fd = valid ? open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC) : -1;
    int error = valid ? errno : EINVAL;
    (*env)->ReleaseStringUTFChars(env, device_path, path);
    if (fd < 0) return state_failure(env, "OPEN", error);
    jint values[STATE_HEADER + MAX_SLOTS * 3] = {0};
    const char *stage = "";
    int success = read_touch_state(fd, values, &stage);
    error = errno;
    close(fd);
    if (!success) return state_failure(env, stage, error);
    int size = STATE_HEADER + values[2] * 3;
    jintArray result = (*env)->NewIntArray(env, size);
    if (result != NULL) (*env)->SetIntArrayRegion(env, result, 0, size, values);
    return result;
}
