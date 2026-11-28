/* Exercise the production ioctl decisions without requiring a particular touch driver. */
#include <sys/ioctl.h>
static int simulated_ioctl(int fd, unsigned long request, ...);
#define ioctl simulated_ioctl
#include "../../main/cpp/input-state.c"
#undef ioctl
#include <assert.h>
#include <stdarg.h>

enum { TYPE_B, TYPE_A_RELEASED, TYPE_A_HELD, TYPE_A_PRESSURE, TYPE_A_UNKNOWN, DENIED, BAD_MT, BAD_SLOT };
static int mode, mt_queries, slot_queries;

static void set_bit(unsigned char *bits, int code) { bits[code / 8] |= (unsigned char)(1U << (code % 8)); }

static int simulated_ioctl(int fd, unsigned long request, ...) {
    (void)fd;
    va_list args;
    va_start(args, request);
    void *data = va_arg(args, void *);
    va_end(args);
    if (request == EVIOCGBIT(EV_ABS, ABS_MAX / 8 + 1)) {
        unsigned char *bits = data;
        set_bit(bits, ABS_MT_POSITION_X); set_bit(bits, ABS_MT_POSITION_Y);
        if (mode == TYPE_B || mode == BAD_MT || mode == BAD_SLOT) set_bit(bits, ABS_MT_SLOT);
        if (mode == TYPE_A_PRESSURE) set_bit(bits, ABS_PRESSURE);
        return ABS_MAX / 8 + 1;
    }
    if (request == EVIOCGBIT(EV_KEY, KEY_MAX / 8 + 1)) {
        if (mode != TYPE_A_PRESSURE && mode != TYPE_A_UNKNOWN) set_bit(data, BTN_TOUCH);
        return KEY_MAX / 8 + 1;
    }
    if (request == EVIOCGKEY(KEY_MAX / 8 + 1)) {
        if (mode == DENIED) { errno = EACCES; return -1; }
        if (mode == TYPE_A_HELD) set_bit(data, BTN_TOUCH);
        return KEY_MAX / 8 + 1;
    }
    if (request == EVIOCGABS(ABS_PRESSURE)) {
        assert(mode == TYPE_A_PRESSURE);
        ((struct input_absinfo *)data)->value = 30;
        return 0;
    }
    if (request == EVIOCGABS(ABS_MT_SLOT)) {
        ++slot_queries;
        assert(mode == TYPE_B || mode == BAD_MT || mode == BAD_SLOT);
        struct input_absinfo *slot = data;
        slot->value = 1; slot->maximum = mode == BAD_SLOT ? MAX_SLOTS : 1;
        return 0;
    }
    if (request == EVIOCGMTSLOTS(3 * sizeof(__s32))) {
        ++mt_queries;
        assert(mode == TYPE_B || mode == BAD_MT);
        if (mode == BAD_MT) { errno = EINVAL; return -1; }
        __s32 *query = data;
        if (query[0] == ABS_MT_POSITION_X) { query[1] = 100; query[2] = 500; }
        else if (query[0] == ABS_MT_POSITION_Y) { query[1] = 200; query[2] = 600; }
        else { assert(query[0] == ABS_MT_TRACKING_ID); query[1] = 1; query[2] = -1; }
        return 0;
    }
    assert(!"unexpected ioctl");
    errno = EINVAL;
    return -1;
}

int main(void) {
    for (mode = TYPE_B; mode <= BAD_SLOT; ++mode) {
        jint values[STATE_HEADER + MAX_SLOTS * 3] = {0};
        const char *stage = "";
        mt_queries = slot_queries = 0;
        int success = read_touch_state(1, values, &stage);
        if (mode == TYPE_B) {
            assert(success && values[0] == 1 && values[1] == 1 && values[2] == 2 && values[3] == 1);
            assert(values[4] == 100 && values[5] == 200 && values[6] == 1);
            assert(values[7] == 500 && values[8] == 600 && values[9] == -1);
            assert(mt_queries == 3 && slot_queries == 1);
        } else if (mode == BAD_MT) {
            assert(!success && errno == EINVAL && strcmp(stage, "MT_QUERY") == 0);
        } else if (mode == BAD_SLOT) {
            assert(!success && errno == EINVAL && strcmp(stage, "SLOT_RANGE") == 0);
        } else if (mode == DENIED) {
            assert(!success && errno == EACCES && strcmp(stage, "KEY_STATE") == 0);
        } else {
            assert(success && values[0] == 0 && values[1] == 0 && values[2] == 1);
            assert(values[3] == (mode != TYPE_A_UNKNOWN));
            assert(values[6] == (mode == TYPE_A_HELD || mode == TYPE_A_PRESSURE ? 0 : -1));
            assert(mt_queries == 0 && slot_queries == 0);
        }
        printf("native case %d passed\n", mode);
    }
    return 0;
}
