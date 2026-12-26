/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * Shows FFmpeg's pictures: their three planes go to the graphics chip as they are, and it makes the colours. That works
 * for all kinds of them, 4:4:4 keeps its full colour, and the surface is free again afterwards for the phone's decoders.
 */
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <jni.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

#include <libavutil/frame.h>
#include <libavutil/pixdesc.h>

#define JAVA(result, name) JNIEXPORT result JNICALL Java_io_github_eugeniusz_1gienek_kinopen_Soft_##name

/* What went wrong, the same numbers are in Soft.java */
enum { SHOWN = 0, NO_GRAPHICS = -1, NO_SURFACE = -2, UNKNOWN_PIXELS = -3 };

/* As in Soft.java */
#define NOT_YET INT64_MIN
#define NEVER (INT64_MIN + 1)
/* Android remembers the times of the last 8 */
enum { WAITING = 8 };

/* What the colours mean, as Android calls it (android/data_space.h): an ordinary picture, and the two kinds of HDR */
enum { ORDINARY = 0, PQ = 163971072, HLG = 168165376 };

typedef struct {
    EGLDisplay display;
    /* With 8 bits for each colour, and with 10 if there's such a one */
    EGLConfig config, deep;
    EGLContext context;
    EGLSurface surface;
    ANativeWindow *window;
    int width, height, space;
    int32_t (*label)(ANativeWindow *, int32_t);
    GLuint program, planes[3];
    int w[3], h[3], bytes;
    PFNEGLPRESENTATIONTIMEANDROIDPROC when;
    PFNEGLGETNEXTFRAMEIDANDROIDPROC number;
    PFNEGLGETFRAMETIMESTAMPSUPPORTEDANDROIDPROC tells;
    PFNEGLGETFRAMETIMESTAMPSANDROIDPROC times;
    /* Those that were sent to the screen: which one, and when it's due. Oldest first */
    struct { EGLuint64KHR number; int64_t due; } sent[WAITING];
    int count, telling, told;
} Screen;

static const char *CORNERS =
        "#version 300 es\n"
        "uniform mat2 turn; out vec2 at;\n"
        "void main() {\n"
        "  vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1);\n"
        "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
        "  at = turn * (vec2(p.x, 1.0 - p.y) - 0.5) + 0.5;\n"
        "}\n";
/* More than 8 bits come as two bytes, low one first: that's still right after the graphics chip has mixed neighbours */
static const char *COLOURS =
        "#version 300 es\n"
        "precision highp float;\n"
        "in vec2 at; out vec4 colour;\n"
        "uniform sampler2D a, b, c; uniform vec2 bytes, shift; uniform vec3 zero; uniform mat3 matrix; uniform int hdr;\n"
        /* For a screen or an Android without HDR: to an ordinary picture, as Hdr.java does it. White is at 203 nits, and what's brighter gets less and
           less room above three quarters of it */
        "vec3 ordinary(vec3 v) {\n"
        "  if (hdr == 1) {\n"
        "    vec3 p = pow(v, vec3(1.0 / 78.84375));\n"
        "    v = pow(max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), vec3(1.0 / 0.1593017578125)) * 10000.0 / 203.0;\n"
        "  } else {\n"
        "    v = mix(v * v / 3.0, (exp((v - 0.55991073) / 0.17883277) + 0.28466892) / 12.0, step(0.5, v));\n"
        "    v *= pow(max(dot(v, vec3(0.2627, 0.6780, 0.0593)), 1e-6), 0.2) * 1000.0 / 203.0;\n"
        "  }\n"
        "  v = max(mat3(1.6605, -0.1246, -0.0182, -0.5876, 1.1329, -0.1006, -0.0728, -0.0083, 1.1187) * v, 0.0);\n"
        "  float m = max(v.r, max(v.g, v.b));\n"
        "  if (m > 0.75) v *= (0.75 + 0.25 * (1.0 - exp((0.75 - m) / 0.6))) / m;\n"
        "  return mix(12.92 * v, 1.055 * pow(v, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, v));\n"
        "}\n"
        "void main() {\n"
        "  vec3 v = vec3(dot(texture(a, at).rg, bytes), dot(texture(b, at + shift).rg, bytes), dot(texture(c, at + shift).rg, bytes));\n"
        "  v = clamp(matrix * (v - zero), 0.0, 1.0);\n"
        "  colour = vec4(hdr == 0 ? v : ordinary(v), 1.0);\n"
        "}\n";

static GLuint shader(GLenum type, const char *source) {
    GLuint s = glCreateShader(type);
    GLint ok = 0;
    glShaderSource(s, 1, &source, NULL);
    glCompileShader(s);
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    return ok ? s : 0;
}

static int prepare(Screen *s) {
    GLuint corners = shader(GL_VERTEX_SHADER, CORNERS), colours = shader(GL_FRAGMENT_SHADER, COLOURS);
    if (!corners || !colours) return 0;
    s->program = glCreateProgram();
    glAttachShader(s->program, corners);
    glAttachShader(s->program, colours);
    glLinkProgram(s->program);
    GLint ok = 0;
    glGetProgramiv(s->program, GL_LINK_STATUS, &ok);
    if (!ok) return 0;
    glUseProgram(s->program);
    glUniform1i(glGetUniformLocation(s->program, "a"), 0);
    glUniform1i(glGetUniformLocation(s->program, "b"), 1);
    glUniform1i(glGetUniformLocation(s->program, "c"), 2);
    return 1;
}

static void leave(Screen *s) {
    if (s->display == EGL_NO_DISPLAY) return;
    eglMakeCurrent(s->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (s->surface != EGL_NO_SURFACE) eglDestroySurface(s->display, s->surface);
    s->surface = EGL_NO_SURFACE;
    if (s->window) {
        /* The phone's decoders say themselves what theirs are */
        if (s->space && s->label) s->label(s->window, ORDINARY);
        ANativeWindow_setBuffersGeometry(s->window, 0, 0, 0);
        ANativeWindow_release(s->window);
    }
    s->window = NULL;
    s->space = ORDINARY;
    s->count = s->telling = 0;
}

static void drop(Screen *s) {
    if (!s) return;
    leave(s);
    if (s->context != EGL_NO_CONTEXT) eglDestroyContext(s->display, s->context);
    free(s);
}

JAVA(jlong, screen)(JNIEnv *env, jclass c) {
    Screen *s = calloc(1, sizeof *s);
    if (!s) return 0;
    s->context = EGL_NO_CONTEXT;
    s->surface = EGL_NO_SURFACE;
    s->display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    const EGLint want[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                           EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE};
    const EGLint deep[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                           EGL_RED_SIZE, 10, EGL_GREEN_SIZE, 10, EGL_BLUE_SIZE, 10, EGL_ALPHA_SIZE, 2, EGL_NONE};
    const EGLint version[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    EGLint count = 0;
    const char *has = NULL;
    if (s->display == EGL_NO_DISPLAY || !eglInitialize(s->display, NULL, NULL)
        || !eglChooseConfig(s->display, want, &s->config, 1, &count) || count < 1
        || !(has = eglQueryString(s->display, EGL_EXTENSIONS))) {
        drop(s);
        return 0;
    }
    /* One that can draw with 8 bits as well as with 10. Since Android 9 a surface can say what its colours mean */
    void *windows = dlopen("libnativewindow.so", RTLD_NOW);
    if (windows) *(void **) &s->label = dlsym(windows, "ANativeWindow_setBuffersDataSpace");
    EGLConfig all[32];
    if (!s->label || !strstr(has, "EGL_KHR_no_config_context") || !eglChooseConfig(s->display, deep, all, 32, &count)) count = 0;
    for (int n = 0; n < count && !s->deep; n++) {
        /* There can be some with more */
        EGLint red = 0;
        if (eglGetConfigAttrib(s->display, all[n], EGL_RED_SIZE, &red) && red == 10) s->deep = all[n];
    }
    if (s->deep) s->context = eglCreateContext(s->display, EGL_NO_CONFIG_KHR, EGL_NO_CONTEXT, version);
    if (s->context == EGL_NO_CONTEXT) {
        s->deep = NULL;
        s->context = eglCreateContext(s->display, s->config, EGL_NO_CONTEXT, version);
    }
    if (s->context == EGL_NO_CONTEXT) {
        drop(s);
        return 0;
    }
    s->when = (PFNEGLPRESENTATIONTIMEANDROIDPROC) eglGetProcAddress("eglPresentationTimeANDROID");
    if (strstr(has, "EGL_ANDROID_get_frame_timestamps")) {
        s->number = (PFNEGLGETNEXTFRAMEIDANDROIDPROC) eglGetProcAddress("eglGetNextFrameIdANDROID");
        s->tells = (PFNEGLGETFRAMETIMESTAMPSUPPORTEDANDROIDPROC) eglGetProcAddress("eglGetFrameTimestampSupportedANDROID");
        s->times = (PFNEGLGETFRAMETIMESTAMPSANDROIDPROC) eglGetProcAddress("eglGetFrameTimestampsANDROID");
    }
    return (jlong) (intptr_t) s;
}

/** What a surface says about its colours, 0 if it says nothing. Another: it says that from now on */
JAVA(jint, label)(JNIEnv *env, jclass c, jobject surface, jboolean change, jint to) {
    static int32_t (*get)(ANativeWindow *), (*set)(ANativeWindow *, int32_t);
    if (!get || !set) {
        void *windows = dlopen("libnativewindow.so", RTLD_NOW);
        if (!windows) return ORDINARY;
        *(void **) &get = dlsym(windows, "ANativeWindow_getBuffersDataSpace");
        *(void **) &set = dlsym(windows, "ANativeWindow_setBuffersDataSpace");
        if (!get || !set) return ORDINARY;
    }
    ANativeWindow *w = ANativeWindow_fromSurface(env, surface);
    if (!w) return ORDINARY;
    int now = get(w);
    if (change) set(w, to);
    ANativeWindow_release(w);
    return now;
}

/** Lets go of the surface, so that somebody else can draw there */
JAVA(void, leave)(JNIEnv *env, jclass c, jlong screen) {
    leave((Screen *) (intptr_t) screen);
}

JAVA(void, closeScreen)(JNIEnv *env, jclass c, jlong screen) {
    drop((Screen *) (intptr_t) screen);
}

static int enter(Screen *s, JNIEnv *env, jobject surface, int width, int height, int space) {
    ANativeWindow *w = ANativeWindow_fromSurface(env, surface);
    if (!w) return NO_SURFACE;
    if (w == s->window && width == s->width && height == s->height && space == s->space) {
        ANativeWindow_release(w);
        return SHOWN;
    }
    leave(s);
    EGLint format = 0;
    EGLConfig config = space && s->deep ? s->deep : s->config;
    eglGetConfigAttrib(s->display, config, EGL_NATIVE_VISUAL_ID, &format);
    ANativeWindow_setBuffersGeometry(w, width, height, format);
    s->window = w;
    s->width = width;
    s->height = height;
    s->space = space;
    s->surface = eglCreateWindowSurface(s->display, config, w, NULL);
    if (s->surface == EGL_NO_SURFACE || !eglMakeCurrent(s->display, s->surface, s->surface, s->context)) {
        leave(s);
        return NO_SURFACE;
    }
    s->telling = s->number && s->tells && s->times && eglSurfaceAttrib(s->display, s->surface, EGL_TIMESTAMPS_ANDROID, EGL_TRUE)
                 && s->tells(s->display, s->surface, EGL_DISPLAY_PRESENT_TIME_ANDROID);
    s->told = 0;
    /* Then it's shown as bright as the screen can */
    if (space && s->label) s->label(w, space);
    if (!s->program && !prepare(s)) return NO_GRAPHICS;
    return SHOWN;
}

static void plane(Screen *s, int n, int w, int h, int bytes, const uint8_t *data, int line) {
    glActiveTexture(GL_TEXTURE0 + n);
    if (w != s->w[n] || h != s->h[n] || !s->planes[n]) {
        if (s->planes[n]) glDeleteTextures(1, &s->planes[n]);
        glGenTextures(1, &s->planes[n]);
        glBindTexture(GL_TEXTURE_2D, s->planes[n]);
        glTexStorage2D(GL_TEXTURE_2D, 1, bytes == 2 ? GL_RG8 : GL_R8, w, h);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        s->w[n] = w;
        s->h[n] = h;
    }
    glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
    glPixelStorei(GL_UNPACK_ROW_LENGTH, line / bytes);
    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, bytes == 2 ? GL_RG : GL_RED, GL_UNSIGNED_BYTE, data);
}

/** From the values as they are stored to red, green and blue */
static void colours(Screen *s, const AVFrame *f, int bits, int rgb, int grey) {
    float most = (float) ((1 << bits) - 1), step = (float) (1 << (bits - 8));
    int full = f->color_range == AVCOL_RANGE_JPEG || (rgb && f->color_range != AVCOL_RANGE_MPEG)
               || f->format == AV_PIX_FMT_YUVJ420P || f->format == AV_PIX_FMT_YUVJ422P || f->format == AV_PIX_FMT_YUVJ444P
               || f->format == AV_PIX_FMT_YUVJ440P;
    float light = full ? 1 : most / (219 * step), colour = full ? 1 : most / (224 * step);
    float dark = full ? 0 : 16 * step / most, middle = 128 * step / most;
    float m[9] = {0}, zero[3] = {dark, middle, middle};
    if (rgb) {
        /* Stored as green, blue, red */
        zero[1] = zero[2] = dark;
        m[1] = m[5] = m[6] = light;
    } else {
        float kr = 0.2126f, kb = 0.0722f;
        switch (f->colorspace) {
            case AVCOL_SPC_BT470BG: case AVCOL_SPC_SMPTE170M: case AVCOL_SPC_FCC: kr = 0.299f; kb = 0.114f; break;
            case AVCOL_SPC_SMPTE240M: kr = 0.212f; kb = 0.087f; break;
            case AVCOL_SPC_BT2020_NCL: case AVCOL_SPC_BT2020_CL: kr = 0.2627f; kb = 0.0593f; break;
            case AVCOL_SPC_BT709: break;
            /* Not said: up to TV size it's the old kind, as Android sees it, too */
            default: if (FFMAX(f->width, f->height) <= 720 && FFMIN(f->width, f->height) <= 576) { kr = 0.299f; kb = 0.114f; }
        }
        float kg = 1 - kr - kb;
        m[0] = m[1] = m[2] = light;
        if (!grey) {
            m[4] = -2 * kb * (1 - kb) / kg * colour;
            m[5] = 2 * (1 - kb) * colour;
            m[6] = 2 * (1 - kr) * colour;
            m[7] = -2 * kr * (1 - kr) / kg * colour;
        }
    }
    glUniformMatrix3fv(glGetUniformLocation(s->program, "matrix"), 1, GL_FALSE, m);
    glUniform3fv(glGetUniformLocation(s->program, "zero"), 1, zero);
    glUniform2f(glGetUniformLocation(s->program, "bytes"), bits > 8 ? 255 / most : 1, bits > 8 ? 255 * 256 / most : 0);
}

/** How late the next one was on the screen, in nanoseconds, or that it isn't known yet */
JAVA(jlong, late)(JNIEnv *env, jclass c, jlong screen) {
    Screen *s = (Screen *) (intptr_t) screen;
    if (s->surface == EGL_NO_SURFACE) return NOT_YET;
    if (!s->telling) return s->told++ ? NOT_YET : NEVER;
    while (s->count) {
        const EGLint what = EGL_DISPLAY_PRESENT_TIME_ANDROID;
        EGLnsecsANDROID shown = EGL_TIMESTAMP_INVALID_ANDROID;
        EGLBoolean known = s->times(s->display, s->surface, s->sent[0].number, 1, &what, &shown);
        if (known && shown == EGL_TIMESTAMP_PENDING_ANDROID) {
            /* It may have been left out for the next one, and then it stays that way */
            if (s->count < WAITING) return NOT_YET;
            shown = EGL_TIMESTAMP_INVALID_ANDROID;
        }
        int64_t due = s->sent[0].due;
        memmove(s->sent, s->sent + 1, --s->count * sizeof *s->sent);
        if (known && shown > 0) return shown - due;
    }
    return NOT_YET;
}

/** Turned clockwise by that many degrees, at that time (of System.nanoTime, 0: now). Due: for late, or 0. Bright: the screen can show HDR */
JAVA(jint, show)(JNIEnv *env, jclass c, jlong screen, jobject surface, jlong picture, jint turned, jlong time, jlong due, jboolean bright) {
    Screen *s = (Screen *) (intptr_t) screen;
    const AVFrame *f = (const AVFrame *) (intptr_t) picture;
    const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(f->format);
    int rgb = d && d->flags & AV_PIX_FMT_FLAG_RGB, grey = d && d->nb_components < 3, bits = d ? d->comp[0].depth : 0;
    if (!d || bits < 8 || d->flags & (AV_PIX_FMT_FLAG_PAL | AV_PIX_FMT_FLAG_HWACCEL | AV_PIX_FMT_FLAG_BE | AV_PIX_FMT_FLAG_FLOAT)
        || (!grey && !(d->flags & AV_PIX_FMT_FLAG_PLANAR)) || d->comp[0].shift || f->linesize[0] <= 0
        || (!grey && (d->comp[1].plane == d->comp[2].plane))) return UNKNOWN_PIXELS;
    int bytes = bits > 8 ? 2 : 1, aside = turned % 180 != 0;

    int space = f->color_trc == AVCOL_TRC_SMPTE2084 ? PQ : f->color_trc == AVCOL_TRC_ARIB_STD_B67 ? HLG : ORDINARY;
    int leaves = space && bright && s->label;
    int r = enter(s, env, surface, aside ? f->height : f->width, aside ? f->width : f->height, leaves ? space : ORDINARY);
    if (r != SHOWN) return r;
    glViewport(0, 0, s->width, s->height);
    if (bytes != s->bytes) s->w[0] = s->w[1] = s->w[2] = 0;
    s->bytes = bytes;
    plane(s, 0, f->width, f->height, bytes, f->data[0], f->linesize[0]);
    int w = AV_CEIL_RSHIFT(f->width, d->log2_chroma_w), h = AV_CEIL_RSHIFT(f->height, d->log2_chroma_h);
    static const uint8_t none[2] = {0, 0};
    for (int n = 1; n < 3; n++) {
        if (grey) plane(s, n, 1, 1, bytes, none, bytes);
        else plane(s, n, w, h, bytes, f->data[n], f->linesize[n]);
    }
    colours(s, f, bits, rgb, grey);
    glUniform1i(glGetUniformLocation(s->program, "hdr"), leaves ? 0 : space == PQ ? 1 : space == HLG ? 2 : 0);
    /* Halved colour usually belongs to the left one of its two pixels, not between them */
    int left = !grey && d->log2_chroma_w == 1 && f->chroma_location != AVCHROMA_LOC_CENTER && f->chroma_location != AVCHROMA_LOC_TOP;
    glUniform2f(glGetUniformLocation(s->program, "shift"), left ? 0.25f / w : 0, 0);
    float angle = turned * (float) M_PI / 180, co = roundf(cosf(angle)), si = roundf(sinf(angle));
    const float turn[4] = {co, -si, si, co};
    glUniformMatrix2fv(glGetUniformLocation(s->program, "turn"), 1, GL_FALSE, turn);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    if (time && s->when) s->when(s->display, s->surface, time);
    EGLuint64KHR number = 0;
    int follow = due && s->telling && s->number(s->display, s->surface, &number);
    if (!eglSwapBuffers(s->display, s->surface)) {
        // It went away in the middle of drawing, or it has to be set up again
        leave(s);
        return NO_SURFACE;
    }
    if (follow) {
        if (s->count == WAITING) memmove(s->sent, s->sent + 1, --s->count * sizeof *s->sent);
        s->sent[s->count].number = number;
        s->sent[s->count++].due = due;
    }
    return SHOWN;
}
