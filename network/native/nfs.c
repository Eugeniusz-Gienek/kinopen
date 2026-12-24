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
 * The way from Nfs.java to libnfs. A "mount" is a connection to a server with one of its exports. Only one thread at a time
 * may use it, except for cut(). Everything that can fail gives back 0 or more, or -errno.
 *
 * Names go through here as bytes: what Java calls UTF-8 in its native calls isn't quite that.
 */

#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <poll.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/time.h>

#include "nfsc/libnfs.h"
#include "libnfs-raw-mount.h"

#define JAVA(type, name) JNIEXPORT type JNICALL Java_io_github_eugeniusz_1gienek_kinopen_network_Nfs_##name

struct mount {
    struct nfs_context *nfs;
    char *piece;
    size_t space;
};

static struct mount *mount_of(jlong handle) {
    return (struct mount *) (intptr_t) handle;
}

/* With a zero at the end. Has to be freed */
static char *text(JNIEnv *env, jbyteArray from) {
    jsize n = (*env)->GetArrayLength(env, from);
    char *s = malloc((size_t) n + 1);
    if (!s) return NULL;
    (*env)->GetByteArrayRegion(env, from, 0, n, (jbyte *) s);
    s[n] = 0;
    return s;
}

static jbyteArray bytes(JNIEnv *env, const char *from, size_t n) {
    jbyteArray a = n > 0x7fffffff ? NULL : (*env)->NewByteArray(env, (jsize) n);
    if (a) (*env)->SetByteArrayRegion(env, a, 0, (jsize) n, (const jbyte *) from);
    return a;
}

/* Some of the library's answers are neither */
static jint result(int r) {
    return r >= -4095 ? r : -EIO;
}

JAVA(jlong, create)(JNIEnv *env, jclass type, jint version, jint port, jint uid, jint gid, jint patience_ms) {
    (void) env;
    (void) type;
    struct mount *m = calloc(1, sizeof *m);
    if (!m) return 0;
    if (!(m->nfs = nfs_init_context()) || nfs_set_version(m->nfs, version)) {
        if (m->nfs) nfs_destroy_context(m->nfs);
        free(m);
        return 0;
    }
    if (port) nfs_set_nfsport(m->nfs, port);
    nfs_set_uid(m->nfs, uid);
    nfs_set_gid(m->nfs, gid);
    nfs_set_readonly(m->nfs, 1);
    /* A connection that breaks is an error here, and Connections makes a new one. The library would try forever */
    nfs_set_autoreconnect(m->nfs, 0);
    nfs_set_retrans(m->nfs, 0);
    nfs_set_timeout(m->nfs, patience_ms);
    /* Folders are asked for only when somebody wants to see them */
    nfs_set_dircache(m->nfs, 0);
    return (jlong) (intptr_t) m;
}

JAVA(jint, mount)(JNIEnv *env, jclass type, jlong handle, jbyteArray server, jbyteArray export) {
    (void) type;
    char *s = text(env, server), *e = text(env, export);
    int r = s && e ? nfs_mount(mount_of(handle)->nfs, s, e) : -ENOMEM;
    free(s);
    free(e);
    return result(r);
}

/* Is it there, and may one know? */
JAVA(jint, stat)(JNIEnv *env, jclass type, jlong handle, jbyteArray path) {
    (void) type;
    struct nfs_stat_64 st;
    char *p = text(env, path);
    int r = p ? nfs_stat64(mount_of(handle)->nfs, p, &st) : -ENOMEM;
    free(p);
    return result(r);
}

/* In the words of the library */
JAVA(jbyteArray, error)(JNIEnv *env, jclass type, jlong handle) {
    (void) type;
    const char *s = nfs_get_error(mount_of(handle)->nfs);
    return s ? bytes(env, s, strlen(s)) : NULL;
}

/* What waits for the server gives up. For any thread, but only before destroy() */
JAVA(void, cut)(JNIEnv *env, jclass type, jlong handle) {
    (void) env;
    (void) type;
    int fd = nfs_get_fd(mount_of(handle)->nfs);
    if (fd >= 0) shutdown(fd, SHUT_RDWR);
}

JAVA(void, destroy)(JNIEnv *env, jclass type, jlong handle) {
    (void) env;
    (void) type;
    struct mount *m = mount_of(handle);
    nfs_destroy_context(m->nfs);
    free(m->piece);
    free(m);
}

struct list {
    char *all;
    size_t used, space;
};

static int add(struct list *l, const void *what, size_t n) {
    if (l->space - l->used < n) {
        size_t space = (l->space + n) * 2 + 4096;
        char *more = realloc(l->all, space);
        if (!more) return -1;
        l->all = more;
        l->space = space;
    }
    memcpy(l->all + l->used, what, n);
    l->used += n;
    return 0;
}

static int64_t big(uint64_t v) {
    return (int64_t) __builtin_bswap64(v);
}

/*
 * One after the other: whether it's a folder (1 byte), size and time in seconds (8 each), the length of the name (4, all of
 * them big end first) and the name. What it is comes back in "how", and then it's null
 */
JAVA(jbyteArray, list)(JNIEnv *env, jclass type, jlong handle, jbyteArray path, jintArray how) {
    (void) type;
    struct nfs_context *nfs = mount_of(handle)->nfs;
    char *folder = text(env, path);
    struct nfsdir *dir = NULL;
    struct list l = {0};
    jbyteArray all = NULL;
    int r = folder ? nfs_opendir(nfs, folder, &dir) : -ENOMEM;
    if (!r) {
        size_t before = strlen(folder);
        for (struct nfsdirent *e; !r && (e = nfs_readdir(nfs, dir)); ) {
            size_t n = strlen(e->name);
            uint32_t kind = e->mode & S_IFMT;
            uint64_t size = e->size, changed = (uint64_t) e->mtime.tv_sec;
            /* By custom not for others to see, and it's not worth asking where they lead to */
            if (!n || e->name[0] == '.') continue;
            if (kind == S_IFLNK || e->type == 5) {
                struct nfs_stat_64 st;
                char *full = malloc(before + n + 2);
                int s = -ENOMEM;
                if (full) {
                    memcpy(full, folder, before);
                    full[before] = '/';
                    memcpy(full + before + 1, e->name, n + 1);
                    s = nfs_stat64(nfs, full, &st);
                }
                free(full);
                if (s) continue; /* It leads nowhere, or out of what the server lets one see */
                kind = st.nfs_mode & S_IFMT;
                size = st.nfs_size;
                changed = st.nfs_mtime;
            }
            char inside = kind == S_IFDIR || e->type == 2;
            if (!inside && kind != S_IFREG && e->type != 1) continue;
            int64_t numbers[2] = {big(size), big(changed)};
            uint32_t length = __builtin_bswap32((uint32_t) n);
            if (add(&l, &inside, 1) || add(&l, numbers, sizeof numbers) || add(&l, &length, 4) || add(&l, e->name, n)) r = -ENOMEM;
        }
        nfs_closedir(nfs, dir);
    }
    if (!r && !(all = bytes(env, l.all, l.used))) r = -ENOMEM;
    free(l.all);
    free(folder);
    jint says = result(r);
    (*env)->SetIntArrayRegion(env, how, 0, 1, &says);
    return all;
}

/* The file and its size come back in "out" */
JAVA(jint, open)(JNIEnv *env, jclass type, jlong handle, jbyteArray path, jlongArray out) {
    (void) type;
    struct nfs_context *nfs = mount_of(handle)->nfs;
    struct nfsfh *file = NULL;
    struct nfs_stat_64 st;
    char *p = text(env, path);
    int r = p ? nfs_open(nfs, p, O_RDONLY, &file) : -ENOMEM;
    free(p);
    if (r) return result(r);
    if ((r = nfs_fstat64(nfs, file, &st))) {
        nfs_close(nfs, file);
        return result(r);
    }
    jlong found[2] = {(jlong) (intptr_t) file, (jlong) st.nfs_size};
    (*env)->SetLongArrayRegion(env, out, 0, 2, found);
    return 0;
}

/* 0: that's the end */
JAVA(jint, read)(JNIEnv *env, jclass type, jlong handle, jlong file, jlong at, jbyteArray into, jint offset, jint length) {
    (void) type;
    struct mount *m = mount_of(handle);
    if (length <= 0) return 0;
    if (m->space < (size_t) length) {
        char *more = realloc(m->piece, (size_t) length);
        if (!more) return -ENOMEM;
        m->piece = more;
        m->space = (size_t) length;
    }
    int r = nfs_pread(m->nfs, (struct nfsfh *) (intptr_t) file, m->piece, (size_t) length, (uint64_t) at);
    if (r > 0) (*env)->SetByteArrayRegion(env, into, offset, r, (const jbyte *) m->piece);
    return result(r);
}

JAVA(void, close)(JNIEnv *env, jclass type, jlong handle, jlong file) {
    (void) env;
    (void) type;
    nfs_close(mount_of(handle)->nfs, (struct nfsfh *) (intptr_t) file);
}

/* All there are, with a zero after each. Null: the server doesn't tell */
JAVA(jbyteArray, exports)(JNIEnv *env, jclass type, jbyteArray server, jint patience_ms) {
    (void) type;
    char *s = text(env, server);
    struct exportnode *all = s ? mount_getexports_timeout(s, patience_ms) : NULL;
    struct list l = {0};
    jbyteArray found = NULL;
    int bad = !all;
    for (struct exportnode *e = all; e && !bad; e = e->ex_next) bad = add(&l, e->ex_dir, strlen(e->ex_dir) + 1);
    if (!bad) found = bytes(env, l.all, l.used);
    if (all) mount_free_export_list(all);
    free(l.all);
    free(s);
    return found;
}
