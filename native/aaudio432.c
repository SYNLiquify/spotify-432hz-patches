/*
 * aaudio432 — in-process hook that retunes Spotify's AAudio output to A4 = 432 Hz.
 *
 * Spotify's native engine (liborbit-jni-spotify.so) bundles Oboe, which resolves AAudio
 * entry points with dlopen("libaaudio.so") + dlsym(). We patch liborbit's GOT slot for
 * dlsym and hand back a wrapper for AAudioStreamBuilder_openStream; after the real call
 * succeeds we apply AAudioStream_setPlaybackParameters(pitch = 432/440, speed = 1.0).
 *
 * Android 17 (API 37) is the first release with that pitch API. Nothing here needs root:
 * the library ships inside the repackaged APK and runs in Spotify's own process.
 */

#define _GNU_SOURCE
#include <android/log.h>
#include <jni.h>
#include <dlfcn.h>
#include <elf.h>
#include <link.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define TAG "AAudio432"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#define PITCH_432 (0.9818182f) /* 432 / 440 */

typedef struct AAudioStream AAudioStream;

/*
 * Layout from aaudio/AAudio.h (API 37) / oboe Definitions.h PlaybackParameters:
 *   fallbackMode, stretchMode, pitch, speed
 * AAUDIO_FALLBACK_MODE_DEFAULT = 0, AAUDIO_STRETCH_MODE_DEFAULT = 0.
 */
typedef struct {
    int32_t fallbackMode;
    int32_t stretchMode;
    float pitch;
    float speed;
} AAudioPlaybackParameters;

typedef int32_t (*open_stream_fn)(void *builder, AAudioStream **stream);
typedef int32_t (*set_playback_params_fn)(AAudioStream *stream,
                                          const AAudioPlaybackParameters *params);
typedef int32_t (*get_playback_params_fn)(AAudioStream *stream, AAudioPlaybackParameters *params);
typedef int32_t (*get_int_fn)(AAudioStream *stream);
typedef int32_t (*set_capacity_fn)(void *builder, int32_t frames);
typedef int32_t (*set_buffer_size_fn)(AAudioStream *stream, int32_t frames);
typedef int32_t (*get_perf_mode_fn)(AAudioStream *stream);
typedef void *(*dlsym_fn)(void *handle, const char *symbol);

/* Current target pitch, flipped by the in-player toggle through JNI. */
static volatile float g_pitch = PITCH_432;
static AAudioStream *volatile g_stream;

static open_stream_fn real_open_stream;
static set_playback_params_fn real_set_params;
static get_playback_params_fn real_get_params;
static set_capacity_fn real_set_capacity = NULL;
static get_int_fn real_get_frames_per_burst;
static get_int_fn real_get_buffer_capacity;
static get_int_fn real_get_buffer_size;
static set_buffer_size_fn real_set_buffer_size;
static get_perf_mode_fn real_get_perf_mode;
static dlsym_fn real_dlsym;
static void *aaudio_handle; /* libaaudio is dlopen'd privately by Oboe; RTLD_DEFAULT cannot see it */
static int patched_targets;
static int open_stream_calls;
static int pitch_ok;
static int pitch_fail;

static void *find_module_base(const char *needle, size_t *size_out);

static void *aaudio_resolve(const char *symbol) {
    if (aaudio_handle == NULL) {
        aaudio_handle = dlopen("libaaudio.so", RTLD_NOW | RTLD_LOCAL);
        if (aaudio_handle == NULL) {
            LOGE("dlopen(libaaudio.so) failed: %s", dlerror());
            return NULL;
        }
        LOGI("resolved libaaudio.so handle");
    }
    return real_dlsym(aaudio_handle, symbol);
}

static int32_t hook_open_stream(void *builder, AAudioStream **stream) {
    if (real_open_stream == NULL) {
        real_open_stream = (open_stream_fn)aaudio_resolve("AAudioStreamBuilder_openStream");
        if (real_open_stream == NULL) {
            LOGE("real AAudioStreamBuilder_openStream unavailable");
            return -1;
        }
    }

    int32_t result = real_open_stream(builder, stream);
    __atomic_add_fetch(&open_stream_calls, 1, __ATOMIC_RELAXED);
    LOGI("AAudioStreamBuilder_openStream -> %d", result);

    if (result != 0 || stream == NULL || *stream == NULL) return result;

    if (real_set_params == NULL) {
        real_set_params = (set_playback_params_fn)aaudio_resolve(
            "AAudioStream_setPlaybackParameters");
        if (real_set_params == NULL) {
            LOGE("AAudioStream_setPlaybackParameters not exported by libaaudio");
        }
    }
    if (real_set_params == NULL) return result;

    g_stream = *stream;

    AAudioPlaybackParameters params;
    memset(&params, 0, sizeof(params));
    params.pitch = g_pitch;
    params.speed = 1.0f;

    int32_t rc = real_set_params(*stream, &params);
    if (rc == 0) {
        __atomic_add_fetch(&pitch_ok, 1, __ATOMIC_RELAXED);
        LOGI("pitch applied: ratio %.7f (432/440), speed 1.0, rc=0", params.pitch);
        if (real_get_params == NULL) {
            real_get_params = (get_playback_params_fn)aaudio_resolve(
                "AAudioStream_getPlaybackParameters");
        }
        if (real_get_params != NULL) {
            AAudioPlaybackParameters actual;
            memset(&actual, 0, sizeof(actual));
            int32_t grc = real_get_params(*stream, &actual);
            LOGI("stream reports pitch=%.7f speed=%.3f (get rc=%d)",
                 actual.pitch, actual.speed, grc);
        }

        /*
         * A pitched stream runs through a resampler, which needs more slack than the raw
         * passthrough path Spotify sized its buffer for; too little causes hardware sink
         * underruns (audible stutter). Ask for at least 4 bursts of buffer.
         */
        if (real_get_frames_per_burst == NULL) {
            real_get_frames_per_burst = (get_int_fn)aaudio_resolve("AAudioStream_getFramesPerBurst");
            real_get_buffer_capacity = (get_int_fn)aaudio_resolve("AAudioStream_getBufferCapacityInFrames");
            real_get_buffer_size = (get_int_fn)aaudio_resolve("AAudioStream_getBufferSizeInFrames");
            real_set_buffer_size = (set_buffer_size_fn)aaudio_resolve("AAudioStream_setBufferSizeInFrames");
            real_get_perf_mode = (get_perf_mode_fn)aaudio_resolve("AAudioStream_getPerformanceMode");
        }
        if (real_get_frames_per_burst != NULL && real_set_buffer_size != NULL) {
            int32_t burst = real_get_frames_per_burst(*stream);
            int32_t capacity = real_get_buffer_capacity ? real_get_buffer_capacity(*stream) : -1;
            int32_t current = real_get_buffer_size ? real_get_buffer_size(*stream) : -1;
            int32_t perf = real_get_perf_mode ? real_get_perf_mode(*stream) : -1;
            LOGI("stream: burst=%d capacity=%d buffer=%d perfMode=%d", burst, capacity, current, perf);

            if (burst > 0 && capacity > 0) {
                int32_t target = burst * 4;
                if (target > capacity) target = capacity;
                if (current >= 0 && target > current) {
                    int32_t applied = real_set_buffer_size(*stream, target);
                    LOGI("buffer grown %d -> %d frames (requested %d, rc=%d)",
                         current, applied, target, applied < 0 ? applied : 0);
                }
            }
        }
    } else {
        __atomic_add_fetch(&pitch_fail, 1, __ATOMIC_RELAXED);
        LOGE("setPlaybackParameters failed: rc=%d (negative = AAudio error code)", rc);
    }
    return result;
}

/* dlopen(3)/dlsym interposition for liborbit only: every other symbol goes straight through. */
/* Pitch forces a resampled path, and Spotify's ~80 ms stream buffer is too thin for it. */
#define MIN_BUFFER_CAPACITY 8192

static int32_t hook_set_capacity(void *builder, int32_t frames) {
    if (real_set_capacity == NULL) {
        real_set_capacity = (set_capacity_fn)aaudio_resolve("AAudioStreamBuilder_setBufferCapacityInFrames");
        if (real_set_capacity == NULL) {
            LOGE("AAudioStreamBuilder_setBufferCapacityInFrames unavailable");
            return -1;
        }
    }
    int32_t wanted = frames;
    if (frames <= 0 || frames < MIN_BUFFER_CAPACITY) wanted = MIN_BUFFER_CAPACITY;
    LOGI("buffer capacity request %d -> %d frames", frames, wanted);
    return real_set_capacity(builder, wanted);
}

static void *hook_dlsym(void *handle, const char *symbol) {
    if (symbol != NULL && strcmp(symbol, "AAudioStreamBuilder_openStream") == 0) {
        LOGI("Oboe resolved AAudioStreamBuilder_openStream -> hooked");
        return (void *)hook_open_stream;
    }
    if (symbol != NULL && strcmp(symbol, "AAudioStreamBuilder_setBufferCapacityInFrames") == 0) {
        real_set_capacity = (set_capacity_fn)real_dlsym(handle, symbol);
        LOGI("Oboe resolved setBufferCapacityInFrames -> hooked");
        return (void *)hook_set_capacity;
    }
    return real_dlsym ? real_dlsym(handle, symbol) : NULL;
}

static void *module_base_from_dyn(ElfW(Dyn) *dyn, void *base, ElfW(Addr) value) {
    if ((uintptr_t)value >= (uintptr_t)base) return (void *)(uintptr_t)value;
    return (void *)((uintptr_t)base + value);
}

static int patch_got(const char *module_name) {
    size_t size = 0;
    void *base = find_module_base(module_name, &size);
    if (base == NULL) return 0;

    ElfW(Ehdr) *ehdr = (ElfW(Ehdr) *)base;
    if (memcmp(ehdr->e_ident, ELFMAG, SELFMAG) != 0) {
        LOGE("%s: not an ELF image", module_name);
        return 0;
    }

    ElfW(Phdr) *phdr = (ElfW(Phdr) *)((uintptr_t)base + ehdr->e_phoff);
    ElfW(Dyn) *dyn = NULL;
    for (int i = 0; i < ehdr->e_phnum; i++) {
        if (phdr[i].p_type == PT_DYNAMIC) {
            dyn = (ElfW(Dyn) *)((uintptr_t)base + phdr[i].p_vaddr);
            break;
        }
    }
    if (dyn == NULL) return 0;

    ElfW(Sym) *symtab = NULL;
    const char *strtab = NULL;
    ElfW(Rela) *jmprel = NULL;
    size_t jmprelsz = 0;
    ElfW(Rela) *rela = NULL;
    size_t relasz = 0;

    for (ElfW(Dyn) *d = dyn; d->d_tag != DT_NULL; d++) {
        switch (d->d_tag) {
            case DT_SYMTAB: symtab = (ElfW(Sym) *)module_base_from_dyn(dyn, base, d->d_un.d_ptr); break;
            case DT_STRTAB: strtab = (const char *)module_base_from_dyn(dyn, base, d->d_un.d_ptr); break;
            case DT_JMPREL: jmprel = (ElfW(Rela) *)module_base_from_dyn(dyn, base, d->d_un.d_ptr); break;
            case DT_PLTRELSZ: jmprelsz = d->d_un.d_val; break;
            case DT_RELA: rela = (ElfW(Rela) *)module_base_from_dyn(dyn, base, d->d_un.d_ptr); break;
            case DT_RELASZ: relasz = d->d_un.d_val; break;
            default: break;
        }
    }
    if (symtab == NULL || strtab == NULL) return 0;

    int count = 0;
    for (int pass = 0; pass < 2; pass++) {
        ElfW(Rela) *table = pass == 0 ? jmprel : rela;
        size_t bytes = pass == 0 ? jmprelsz : relasz;
        if (table == NULL || bytes == 0) continue;

        for (size_t i = 0; i < bytes / sizeof(ElfW(Rela)); i++) {
            ElfW(Rela) *r = table + i;
            if (ELF64_R_SYM(r->r_info) == 0) continue;
            const char *name = strtab + symtab[ELF64_R_SYM(r->r_info)].st_name;
            if (strcmp(name, "dlsym") != 0) continue;

            uintptr_t *slot = (uintptr_t *)((uintptr_t)base + r->r_offset);
            if (*slot == (uintptr_t)hook_dlsym) continue; /* already hooked */
            uintptr_t page = (uintptr_t)slot & ~(uintptr_t)(getpagesize() - 1);
            if (mprotect((void *)page, getpagesize(), PROT_READ | PROT_WRITE) != 0) {
                LOGE("mprotect failed for dlsym slot");
                continue;
            }
            *slot = (uintptr_t)hook_dlsym;
            mprotect((void *)page, getpagesize(), PROT_READ);
            count++;
        }
    }

    if (count > 0) {
        __atomic_add_fetch(&patched_targets, 1, __ATOMIC_RELAXED);
        LOGI("%s: patched %d dlsym GOT slot(s)", module_name, count);
    } else {
        LOGE("%s: no dlsym GOT slot found (already resolved?)", module_name);
    }
    return count;
}

struct module_lookup {
    const char *needle;
    void *base;
    size_t size;
};

static int module_callback(struct dl_phdr_info *info, size_t size, void *data) {
    (void)size;
    struct module_lookup *lookup = (struct module_lookup *)data;
    if (info->dlpi_name == NULL || strstr(info->dlpi_name, lookup->needle) == NULL) return 0;

    lookup->base = (void *)info->dlpi_addr;
    lookup->size = 0;
    for (int i = 0; i < info->dlpi_phnum; i++) {
        const ElfW(Phdr) *ph = &info->dlpi_phdr[i];
        if (ph->p_type == PT_LOAD) {
            size_t end = ph->p_vaddr + ph->p_memsz;
            if (end > lookup->size) lookup->size = end;
        }
    }
    return 1;
}

static void *find_module_base(const char *needle, size_t *size_out) {
    struct module_lookup lookup = {needle, NULL, 0};
    dl_iterate_phdr(module_callback, &lookup);
    if (size_out != NULL) *size_out = lookup.size;
    return lookup.base;
}

static void *watch_modules(void *unused) {
    (void)unused;
    /* liborbit is normally loaded before playback, but poll in case it is not yet. */
    for (int i = 0; i < 300 && patched_targets == 0; i++) {
        patch_got("liborbit-jni-spotify.so");
        if (patched_targets == 0) usleep(200000);
    }
    LOGI("hook ready: patched_targets=%d", patched_targets);
    return NULL;
}

__attribute__((constructor)) static void aaudio432_init(void) {
    real_dlsym = (dlsym_fn)dlsym(RTLD_DEFAULT, "dlsym");
    if (real_dlsym == NULL) {
        LOGE("cannot resolve dlsym");
        return;
    }
    LOGI("loading: hooking Oboe AAudio lookup for 432 Hz");

    patch_got("liborbit-jni-spotify.so");

    pthread_t thread;
    if (pthread_create(&thread, NULL, watch_modules, NULL) == 0) {
        pthread_detach(thread);
    }
}

/* Called from the app's toggle button: retunes the stream that is playing right now. */
JNIEXPORT void JNICALL
Java_app_spotify432_Audio432Hz_setPitchNative(JNIEnv *env, jclass clazz, jfloat pitch) {
    (void)env;
    (void)clazz;

    if (!(pitch > 0.5f && pitch < 2.0f)) {
        LOGE("ignoring out-of-range pitch %.4f", (double)pitch);
        return;
    }

    g_pitch = pitch;
    LOGI("pitch toggled to %.7f (A4 %s)", (double)pitch, pitch < 1.0f ? "432" : "440");

    AAudioStream *stream = g_stream;
    if (stream == NULL || real_set_params == NULL) {
        LOGI("no live stream yet; next stream will use %.7f", (double)pitch);
        return;
    }

    AAudioPlaybackParameters params;
    memset(&params, 0, sizeof(params));
    params.pitch = pitch;
    params.speed = 1.0f;

    int32_t rc = real_set_params(stream, &params);
    LOGI("live stream pitch -> %.7f, rc=%d", (double)pitch, rc);
}
