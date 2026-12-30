/*
 * SnipJPEG native bridge: lossless JPEG cropping via libjpeg-turbo.
 *
 * The crop uses the same pipeline as jpegtran: read the source as DCT
 * coefficients, copy the requested (iMCU-aligned) block region verbatim,
 * and write it back - no recompression, hence lossless (coefficients are
 * preserved exactly; only the scan/Huffman encoding differs). Output is
 * always encoded as progressive JPEG via jpeg_simple_progression(); the
 * original Huffman tables are re-derived by the encoder's optimization pass.
 *
 * Metadata is saved by libjpeg-turbo's marker list, including COM/APPn segments
 * between progressive scans, and copied to the output with jcopy_markers_execute():
 * EXIF (APP1), non-Exif APP1 (XMP etc.), ICC (APP2), non-ICC APP2 (MPF/FPXR
 * etc.), COM (0xFE, each segment kept individually) and the remaining generic
 * APPn segments. The encoder handles duplicate JFIF APP0 / Adobe APP14 headers.
 *
 * The Exif APP1 payload is adjusted in place after cropping: the stored image
 * dimensions (IFD0 ImageWidth/ImageLength, ExifIFD PixelX/YDimension) are
 * rewritten to the output size, and the embedded IFD1 thumbnail (which would
 * otherwise still show the uncropped original) is detached and zeroed. No
 * byte offsets or payload length change, so unrelated tags - including
 * Orientation, GPS and MakerNote offsets - stay valid.
 *
 * The caller may opt out of metadata preservation (keep_meta = 0): every
 * collected segment (EXIF / XMP / ICC / COM / generic APPn) is then dropped
 * from the output, and no EXIF dimension fix-up / thumbnail removal runs.
 * The structural JFIF APP0 / Adobe APP14 headers re-derived by the encoder
 * are unaffected (they are not part of the collected metadata).
 */
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <setjmp.h>
#include <android/log.h>

#include "jpeglib.h"
#include "transupp.h"
#include "jpegint.h" /* master->lossless（ロスレス JPEG 判定）のため */

#define NLOG_TAG "SnipJPEG-NATIVE"

/* ---------- libjpeg error trapping ---------- */

typedef struct {
    struct jpeg_error_mgr pub;
    jmp_buf *jmpbuf;
} snip_error_mgr;

static void snip_error_exit(j_common_ptr cinfo) {
    char buf[JMSG_LENGTH_MAX];
    (*(cinfo->err->format_message))(cinfo, buf);
    __android_log_print(ANDROID_LOG_ERROR, NLOG_TAG, "libjpeg error: %s", buf);
    snip_error_mgr *err = (snip_error_mgr *)cinfo->err;
    longjmp(*err->jmpbuf, 1);
}

static void snip_output_message(j_common_ptr cinfo) {
    char buf[JMSG_LENGTH_MAX];
    (*(cinfo->err->format_message))(cinfo, buf);
    __android_log_print(ANDROID_LOG_WARN, NLOG_TAG, "libjpeg: %s", buf);
}

/* ---------- metadata walking for readInfo (EXIF / ICC / APPn / COM) ---------- */

typedef struct {
    unsigned char *exif;
    size_t exif_len;
    unsigned char **icc;
    size_t *icc_len;
    int icc_count;
    /* generic APPn: APP0 other than the JFIF header itself (JFXX etc.),
     * non-Exif APP1 (XMP etc.), non-ICC APP2 (MPF/FPXR etc.), APP3-APP13,
     * APP15, and APP14 other than the Adobe marker. The real JFIF APP0 /
     * Adobe APP14 are re-derived by the encoder. */
    int *appn_marker;
    unsigned char **appn;
    size_t *appn_len;
    int appn_count;
    /* COM segments, kept individually (not concatenated) */
    unsigned char **com;
    size_t *com_len;
    int com_count;
} snip_meta;

static void snip_meta_free(snip_meta *m) {
    free(m->exif);
    for (int i = 0; i < m->icc_count; i++) free(m->icc[i]);
    free(m->icc);
    free(m->icc_len);
    for (int i = 0; i < m->appn_count; i++) free(m->appn[i]);
    free(m->appn);
    free(m->appn_len);
    free(m->appn_marker);
    for (int i = 0; i < m->com_count; i++) free(m->com[i]);
    free(m->com);
    free(m->com_len);
    memset(m, 0, sizeof(*m));
}

/**
 * マーカー配列（ポインタ配列と長さ配列）を 1 要素分拡張する。
 * realloc が成功した側は即座にフィールドへ反映するため、片方が失敗しても
 * 既存ポインタが解放済み領域を指す（UAF）ことはない。失敗時は 0 を返す。
 */
static int snip_meta_grow(unsigned char ***items, size_t **lens, int count) {
    unsigned char **n_items =
        (unsigned char **)realloc(*items, (size_t)(count + 1) * sizeof(*n_items));
    if (n_items == NULL) return 0;
    *items = n_items;
    size_t *n_lens = (size_t *)realloc(*lens, (size_t)(count + 1) * sizeof(*n_lens));
    if (n_lens == NULL) return 0;
    *lens = n_lens;
    return 1;
}

/** 汎用 APPn 用に、マーカー番号配列と本体配列を 1 要素分拡張する。 */
static int snip_meta_grow_appn(snip_meta *m) {
    int *n_mark =
        (int *)realloc(m->appn_marker, (size_t)(m->appn_count + 1) * sizeof(*n_mark));
    if (n_mark == NULL) return 0;
    m->appn_marker = n_mark;
    return snip_meta_grow(&m->appn, &m->appn_len, m->appn_count);
}

/** Copy one marker payload. malloc(0) may return NULL for a valid empty marker. */
static unsigned char *snip_meta_copy(const unsigned char *data, size_t len) {
    unsigned char *copy = (unsigned char *)malloc(len == 0 ? 1 : len);
    if (copy == NULL) return NULL;
    if (len > 0) memcpy(copy, data, len);
    return copy;
}

/** Store one COM/APPn payload in [m]. Returns 0 only on allocation failure. */
static int snip_meta_add(snip_meta *m, int marker,
                         const unsigned char *data, size_t len) {
    if (marker == JPEG_APP0 + 1 && len >= 6 &&
        memcmp(data, "Exif\0\0", 6) == 0) {
        /* readInfo uses the last EXIF segment, as before. */
        unsigned char *copy = snip_meta_copy(data, len);
        if (copy == NULL) return 0;
        free(m->exif);
        m->exif = copy;
        m->exif_len = len;
        return 1;
    }
    if (marker == JPEG_APP0 + 2 && len >= 12 &&
        memcmp(data, "ICC_PROFILE", 11) == 0) {
        if (!snip_meta_grow(&m->icc, &m->icc_len, m->icc_count)) return 0;
        unsigned char *copy = snip_meta_copy(data, len);
        if (copy == NULL) return 0;
        m->icc[m->icc_count] = copy;
        m->icc_len[m->icc_count] = len;
        m->icc_count++;
        return 1;
    }
    if (marker == JPEG_COM) {
        if (!snip_meta_grow(&m->com, &m->com_len, m->com_count)) return 0;
        unsigned char *copy = snip_meta_copy(data, len);
        if (copy == NULL) return 0;
        m->com[m->com_count] = copy;
        m->com_len[m->com_count] = len;
        m->com_count++;
        return 1;
    }
    if (marker >= JPEG_APP0 && marker <= JPEG_APP0 + 15) {
        /* JFIF and Adobe headers are re-derived by the encoder. */
        int keep = 1;
        if (marker == JPEG_APP0)
            keep = (len < 5 || memcmp(data, "JFIF\0", 5) != 0);
        else if (marker == JPEG_APP0 + 14)
            keep = (len < 5 || memcmp(data, "Adobe", 5) != 0);
        if (!keep) return 1;
        if (!snip_meta_grow_appn(m)) return 0;
        unsigned char *copy = snip_meta_copy(data, len);
        if (copy == NULL) return 0;
        m->appn_marker[m->appn_count] = marker;
        m->appn[m->appn_count] = copy;
        m->appn_len[m->appn_count] = len;
        m->appn_count++;
        return 1;
    }
    return 1;
}

/**
 * Walk the complete JPEG marker stream, including markers between scans.
 * Entropy-coded data is skipped without decoding it. This is used by readInfo
 * to find EXIF orientation without allocating the full coefficient array.
 */
static int snip_meta_walk(const char *path, snip_meta *m) {
    memset(m, 0, sizeof(*m));
    FILE *f = fopen(path, "rb");
    if (f == NULL) return -1;

    int c1 = fgetc(f);
    int c2 = fgetc(f);
    if (c1 != 0xFF || c2 != 0xD8) { fclose(f); return -1; } /* SOI */

    int in_scan = 0;
    int c, next;
    unsigned char lenbuf[2];
    long len, payload_len;

    for (;;) {
        c = fgetc(f);
        if (c == EOF) goto fail;

        if (in_scan) {
            if (c != 0xFF) continue; /* entropy-coded data */
            next = fgetc(f);
            while (next == 0xFF) next = fgetc(f); /* fill bytes */
            if (next == EOF) goto fail;
            /* FF00 is a stuffed data byte; RSTn/TEM do not end the scan. */
            if (next == 0x00 || (next >= 0xD0 && next <= 0xD7) || next == 0x01)
                continue;
            c = next; /* another marker ends the current scan */
            in_scan = 0;
        } else {
            if (c != 0xFF) goto fail;
            next = fgetc(f);
            while (next == 0xFF) next = fgetc(f); /* fill bytes */
            if (next == EOF) goto fail;
            c = next;
        }

        if (c == 0xD9) break; /* EOI */
        if (c == 0xD8 || c == 0x01 || (c >= 0xD0 && c <= 0xD7)) continue;
        if (c == 0x00) goto fail; /* stuffed bytes are only valid in scan data */

        if (fread(lenbuf, 1, 2, f) != 2) goto fail;
        len = ((long)lenbuf[0] << 8) | lenbuf[1];
        if (len < 2) goto fail;
        payload_len = len - 2;

        if (c == 0xDA) { /* SOS header; entropy data follows */
            if (fseek(f, payload_len, SEEK_CUR) != 0) goto fail;
            in_scan = 1;
            continue;
        }

        if ((c >= 0xE0 && c <= 0xEF) || c == 0xFE) {
            size_t payload_size = (size_t)payload_len;
            unsigned char *buf = (unsigned char *)malloc(payload_size == 0 ? 1 : payload_size);
            if (buf == NULL) goto fail;
            if (fread(buf, 1, payload_size, f) != payload_size) {
                free(buf);
                goto fail;
            }
            if (!snip_meta_add(m, c, buf, payload_size)) {
                free(buf);
                goto fail;
            }
            free(buf);
        } else if (fseek(f, payload_len, SEEK_CUR) != 0) {
            goto fail;
        }
    }

    fclose(f);
    return 0;

fail:
    fclose(f);
    return -1;
}

/* ---------- EXIF orientation parsing (IFD0 tag 0x0112) ---------- */

static uint16_t rd16(const unsigned char *p, int little) {
    return little
               ? (uint16_t)(p[0] | ((uint16_t)p[1] << 8))
               : (uint16_t)((p[0] << 8) | p[1]);
}

static uint32_t rd32(const unsigned char *p, int little) {
    return little
               ? (uint32_t)(p[0] | ((uint32_t)p[1] << 8) |
                            ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24))
               : (uint32_t)((p[0] << 24) | (p[1] << 16) | (p[2] << 8) | p[3]);
}

/** EXIF orientation を 1..8 に正規化する（範囲外・不正値は 1 = 正立扱い）。 */
static int sanitize_orientation(uint32_t v) {
    return (v >= 1 && v <= 8) ? (int)v : 1;
}

/** APP1 Exif ペイロード（先頭に "Exif\0\0"）から Orientation を読む。既定 1。 */
static int parse_orientation(const unsigned char *exif, size_t len) {
    if (exif == NULL || len < 6 + 8) return 1;
    /* "Exif\0\0" を飛ばした先が TIFF ヘッダ（バイトオーダーはこの位置） */
    const unsigned char *tiff = exif + 6;
    const size_t tlen = len - 6;
    int little;
    if (tiff[0] == 'I' && tiff[1] == 'I') little = 1;
    else if (tiff[0] == 'M' && tiff[1] == 'M') little = 0;
    else return 1;

    if (rd16(tiff + 2, little) != 42) return 1;
    const uint32_t ifd0 = rd32(tiff + 4, little);
    /* オフセットは size_t で扱い、ポインタを生成する前に範囲を検証する
     * （32bit での uint32 加算ラップによる範囲外読み出し防止）。 */
    if ((size_t)ifd0 > tlen || tlen - (size_t)ifd0 < 2) return 1;
    const uint16_t count = rd16(tiff + ifd0, little);
    for (uint16_t i = 0; i < count; i++) {
        const size_t entry_off = (size_t)ifd0 + 2 + (size_t)i * 12;
        if (entry_off > tlen || tlen - entry_off < 12) break;
        const unsigned char *e = tiff + entry_off;
        if (rd16(e, little) == 0x0112) {
            const uint16_t type = rd16(e + 2, little);
            if (type == 3) return sanitize_orientation(rd16(e + 8, little));
            if (type == 4) return sanitize_orientation(rd32(e + 8, little));
            return 1;
        }
    }
    return 1;
}

/* ---------- EXIF dimension fix-up / thumbnail removal (after crop) ---------- */

/** IFD エントリの値フィールドへ 1 コンポーネントの寸法を書き込む（SHORT/LONG のみ）。 */
static void set_exif_dimension(unsigned char *e, int little, uint32_t value) {
    if (rd32(e + 4, little) != 1) return;
    const uint16_t type = rd16(e + 2, little);
    if (type == 3) {
        if (value > 0xFFFF) value = 0xFFFF;
        if (little) {
            e[8] = (unsigned char)(value & 0xFF);
            e[9] = (unsigned char)((value >> 8) & 0xFF);
        } else {
            e[8] = (unsigned char)((value >> 8) & 0xFF);
            e[9] = (unsigned char)(value & 0xFF);
        }
    } else if (type == 4) {
        if (little) {
            e[8] = (unsigned char)(value & 0xFF);
            e[9] = (unsigned char)((value >> 8) & 0xFF);
            e[10] = (unsigned char)((value >> 16) & 0xFF);
            e[11] = (unsigned char)((value >> 24) & 0xFF);
        } else {
            e[8] = (unsigned char)((value >> 24) & 0xFF);
            e[9] = (unsigned char)((value >> 16) & 0xFF);
            e[10] = (unsigned char)((value >> 8) & 0xFF);
            e[11] = (unsigned char)(value & 0xFF);
        }
    }
}

/**
 * 切り抜き後のサイズへ EXIF（"Exif\0\0" を含む APP1 ペイロード）をインプレース修正する。
 *
 * - IFD0 の ImageWidth/ImageLength と ExifIFD の PixelXDimension/PixelYDimension
 *   （存在すれば）を出力サイズへ書き換える。型は元の SHORT/LONG を維持する。
 * - IFD1（サムネイル）は切り抜き前の画像のままなので、IFD0 の next IFD ポインタを
 *   0 にして切り離し、サムネイル JPEG と IFD1 本体もゼロ埋めして内容を消す。
 * - バイト長・オフセットを一切変えないため、Orientation / GPS / Interop /
 *   MakerNote などのオフセットは有効なまま保たれる。
 * 破損・非対応の EXIF は何もしない（出力自体は成功させる）。
 */
static void fixup_exif_after_crop(unsigned char *exif, size_t len,
                                  uint32_t width, uint32_t height) {
    if (exif == NULL || len < 6 + 8) return;
    if (memcmp(exif, "Exif\0\0", 6) != 0) return;
    unsigned char *tiff = exif + 6;
    const size_t tlen = len - 6;
    int little;
    if (tiff[0] == 'I' && tiff[1] == 'I') little = 1;
    else if (tiff[0] == 'M' && tiff[1] == 'M') little = 0;
    else return;
    if (rd16(tiff + 2, little) != 42) return;

    const uint32_t ifd0 = rd32(tiff + 4, little);
    if ((size_t)ifd0 > tlen || tlen - (size_t)ifd0 < 2) return;
    const size_t i0 = (size_t)ifd0;
    const uint16_t count = rd16(tiff + i0, little);
    const size_t dir_bytes = 2 + (size_t)count * 12;
    if (tlen - i0 < dir_bytes) return; /* エントリ領域が途中で切れている */

    /* IFD0: 主画像の寸法と ExifIFD ポインタを処理 */
    uint32_t exif_ifd = 0;
    for (uint16_t i = 0; i < count; i++) {
        unsigned char *e = tiff + i0 + 2 + (size_t)i * 12;
        const uint16_t tag = rd16(e, little);
        if (tag == 0x0100) {
            set_exif_dimension(e, little, width);
        } else if (tag == 0x0101) {
            set_exif_dimension(e, little, height);
        } else if (tag == 0x8769 && rd16(e + 2, little) == 4 &&
                   rd32(e + 4, little) == 1) {
            exif_ifd = rd32(e + 8, little);
        }
    }

    /* ExifIFD: PixelXDimension (0xA002) / PixelYDimension (0xA003) */
    if (exif_ifd != 0 && (size_t)exif_ifd < tlen && tlen - (size_t)exif_ifd >= 2) {
        const size_t si = (size_t)exif_ifd;
        const uint16_t scount = rd16(tiff + si, little);
        if (tlen - si >= 2 + (size_t)scount * 12) {
            for (uint16_t i = 0; i < scount; i++) {
                unsigned char *e = tiff + si + 2 + (size_t)i * 12;
                const uint16_t tag = rd16(e, little);
                if (tag == 0xA002) set_exif_dimension(e, little, width);
                else if (tag == 0xA003) set_exif_dimension(e, little, height);
            }
        }
    }

    /* IFD1（サムネイル IFD）の切り離し。IFD0 末尾の next IFD ポインタが対象 */
    const size_t next_off = i0 + dir_bytes;
    if (tlen - next_off < 4) return;
    const uint32_t ifd1 = rd32(tiff + next_off, little);
    if (ifd1 != 0 && (size_t)ifd1 < tlen && tlen - (size_t)ifd1 >= 2) {
        const size_t i1 = (size_t)ifd1;
        const uint16_t n1 = rd16(tiff + i1, little);
        const size_t d1_bytes = 2 + (size_t)n1 * 12;
        if (tlen - i1 >= d1_bytes) {
            uint32_t thumb_off = 0, thumb_len = 0;
            for (uint16_t i = 0; i < n1; i++) {
                const unsigned char *e = tiff + i1 + 2 + (size_t)i * 12;
                const uint16_t tag = rd16(e, little);
                if (rd16(e + 2, little) != 4 || rd32(e + 4, little) != 1) continue;
                if (tag == 0x0201) thumb_off = rd32(e + 8, little);      /* JPEGInterchangeFormat */
                else if (tag == 0x0202) thumb_len = rd32(e + 8, little); /* ...Length */
            }
            if (thumb_off != 0 && thumb_len != 0 &&
                (size_t)thumb_off < tlen &&
                tlen - (size_t)thumb_off >= (size_t)thumb_len) {
                memset(tiff + thumb_off, 0, (size_t)thumb_len);
            }
            memset(tiff + i1, 0, d1_bytes);
        }
    }
    memset(tiff + next_off, 0, 4);
}

/* ---------- internal implementations ---------- */

/* result: [width, height, iMCU width px, iMCU height px, progressive(0/1),
 *          orientation(1..8), lossless(0/1), coefficient memory estimate MB] */
static int do_read_info(const char *path, int result[8]) {
    /* libjpeg が変更する構造体は自動変数ではなくヒープ上に置く。
     * longjmp 後も cleanup で有効なポインタを参照できるようにするため。 */
    j_decompress_ptr cinfo = NULL;
    snip_error_mgr *jerr = NULL;
    FILE *volatile fp = NULL;
    volatile int rc = -1;
    volatile int created = 0;
    jmp_buf jmp;

    cinfo = (j_decompress_ptr)calloc(1, sizeof(*cinfo));
    jerr = (snip_error_mgr *)calloc(1, sizeof(*jerr));
    if (cinfo == NULL || jerr == NULL) {
        free(cinfo);
        free(jerr);
        return -1;
    }
    cinfo->err = jpeg_std_error(&jerr->pub);
    jerr->pub.error_exit = snip_error_exit;
    jerr->pub.output_message = snip_output_message;

    if (setjmp(jmp) != 0) goto cleanup;
    jerr->jmpbuf = &jmp;

    jpeg_create_decompress(cinfo);
    created = 1;
    fp = fopen(path, "rb");
    if (fp == NULL) goto cleanup;
    jpeg_stdio_src(cinfo, fp);
    jpeg_read_header(cinfo, TRUE);

    result[0] = (int)cinfo->image_width;
    result[1] = (int)cinfo->image_height;
    int hs = (cinfo->num_components == 1) ? 1 : cinfo->max_h_samp_factor;
    int vs = (cinfo->num_components == 1) ? 1 : cinfo->max_v_samp_factor;
    /* iMCU size in samples: max sampling factor x DCT block size.
     * (Lossless coefficient copying never scales the DCT, so DCTSIZE always
     *  applies; field names for scaled sizes differ across JPEG_LIB_VERSION.) */
    result[2] = hs * DCTSIZE; /* iMCU width in samples */
    result[3] = vs * DCTSIZE; /* iMCU height in samples */
    result[4] = cinfo->progressive_mode ? 1 : 0;
    /* ロスレス JPEG（SOF3 等）は係数コピー不可：UI 入力で拒否するためフラグとして返す */
    result[6] = cinfo->master->lossless ? 1 : 0;
    /* 係数展開メモリ推定（MB）：ロスレス切り抜きはソース全体を DCT 係数として読み込む。
     * 総サンプル数 = MCU 列数 × MCU 行数 × MCU あたりサンプル数、1 サンプルは sizeof(JCOEF)。
     * Kotlin 側で端末メモリ予算との比較に使う（正確な値ではないが支配項を覆える）。
     * グレースケールは iMCU 算出・transupp と同様に 1x1 サンプリングとして扱う。
     * 32bit ABI では long が 32bit のため int64_t を使う（巨大画像でのオーバーフロー防止）。 */
    {
        int64_t mcuW = (int64_t)hs * DCTSIZE;
        int64_t mcuH = (int64_t)vs * DCTSIZE;
        int64_t mcuCols = ((int64_t)cinfo->image_width + mcuW - 1) / mcuW;
        int64_t mcuRows = ((int64_t)cinfo->image_height + mcuH - 1) / mcuH;
        int64_t samplesPerMcu = 0;
        if (cinfo->num_components == 1) {
            samplesPerMcu = (int64_t)DCTSIZE2;
        } else {
            for (int i = 0; i < cinfo->num_components; i++) {
                samplesPerMcu += (int64_t)cinfo->comp_info[i].h_samp_factor
                                * cinfo->comp_info[i].v_samp_factor * DCTSIZE2;
            }
        }
        int64_t estBytes = mcuCols * mcuRows * samplesPerMcu * (int64_t)sizeof(JCOEF);
        result[7] = (int)(estBytes >> 20);
    }
    {
        snip_meta meta;
        int walk_rc = snip_meta_walk(path, &meta);
        if (walk_rc == 0)
            result[5] = parse_orientation(meta.exif, meta.exif_len);
        else
            result[5] = 1;
        snip_meta_free(&meta);
    }
    rc = 0;

cleanup:
    if (fp != NULL) fclose(fp);
    if (created) jpeg_destroy_decompress(cinfo);
    free(jerr);
    free(cinfo);
    return rc;
}

static int do_crop(const char *src, const char *dst, int x, int y, int w, int h,
                   int keep_meta) {
    /* libjpeg が変更する構造体はヒープ上に置く。
     * longjmp 後の cleanup でも、setjmp 後に変更された自動変数を参照しない。 */
    j_decompress_ptr srcinfo = NULL;
    j_compress_ptr dstinfo = NULL;
    snip_error_mgr *jerr_s = NULL;
    snip_error_mgr *jerr_d = NULL;
    jpeg_transform_info xopt;
    jvirt_barray_ptr *src_coefs = NULL;
    jvirt_barray_ptr *dst_coefs = NULL;
    FILE *volatile fs = NULL;
    FILE *volatile fd = NULL;
    volatile int src_created = 0;
    volatile int dst_created = 0;
    volatile int rc = -1;
    jmp_buf jmp;
    char spec[64];

    srcinfo = (j_decompress_ptr)calloc(1, sizeof(*srcinfo));
    dstinfo = (j_compress_ptr)calloc(1, sizeof(*dstinfo));
    jerr_s = (snip_error_mgr *)calloc(1, sizeof(*jerr_s));
    jerr_d = (snip_error_mgr *)calloc(1, sizeof(*jerr_d));
    if (srcinfo == NULL || dstinfo == NULL || jerr_s == NULL || jerr_d == NULL) {
        free(srcinfo);
        free(dstinfo);
        free(jerr_s);
        free(jerr_d);
        return -1;
    }
    memset(&xopt, 0, sizeof(xopt));

    srcinfo->err = jpeg_std_error(&jerr_s->pub);
    jerr_s->pub.error_exit = snip_error_exit;
    jerr_s->pub.output_message = snip_output_message;
    dstinfo->err = jpeg_std_error(&jerr_d->pub);
    jerr_d->pub.error_exit = snip_error_exit;
    jerr_d->pub.output_message = snip_output_message;

    if (setjmp(jmp) != 0) goto cleanup;
    jerr_s->jmpbuf = &jmp;
    jerr_d->jmpbuf = &jmp;

    jpeg_create_decompress(srcinfo);
    src_created = 1;
    fs = fopen(src, "rb");
    if (fs == NULL) goto cleanup;
    jpeg_stdio_src(srcinfo, fs);
    /* Save COM and every APPn marker, including markers between scans. */
    jcopy_markers_setup(srcinfo, keep_meta ? JCOPYOPT_ALL : JCOPYOPT_NONE);
    jpeg_read_header(srcinfo, TRUE);

    snprintf(spec, sizeof(spec), "%dx%d+%d+%d", w, h, x, y);
    if (!jtransform_parse_crop_spec(&xopt, spec)) goto cleanup;
    if (!jtransform_request_workspace(srcinfo, &xopt)) goto cleanup;

    /* read source as DCT coefficients */
    src_coefs = jpeg_read_coefficients(srcinfo);

    /* destination inherits source tables; adjust for the crop region */
    jpeg_create_compress(dstinfo);
    dst_created = 1;
    jpeg_copy_critical_parameters(srcinfo, dstinfo);
    /* always emit progressive JPEG (coefficients untouched: lossless) */
    jpeg_simple_progression(dstinfo);
    /* Huffman テーブルを最適化して再生成する（DCT 係数は変更しない） */
    dstinfo->optimize_coding = TRUE;
    dst_coefs = jtransform_adjust_parameters(srcinfo, dstinfo, src_coefs, &xopt);

    /* EXIF の寸法を実際の出力サイズへ更新し、切り抜き前のサムネイルを除去する。
     * marker_list には全スキャンの APP1 も含まれる。 */
    if (keep_meta) {
        for (jpeg_saved_marker_ptr marker = srcinfo->marker_list;
             marker != NULL; marker = marker->next) {
            if (marker->marker == JPEG_APP0 + 1 && marker->data_length >= 6 &&
                memcmp(marker->data, "Exif\0\0", 6) == 0) {
                fixup_exif_after_crop(marker->data, marker->data_length,
                                      (uint32_t)xopt.output_width,
                                      (uint32_t)xopt.output_height);
            }
        }
    }

    /* coefficients are fully consumed; close the input before writing */
    fclose(fs);
    fs = NULL;

    fd = fopen(dst, "wb");
    if (fd == NULL) goto cleanup;
    jpeg_stdio_dest(dstinfo, fd);
    jpeg_write_coefficients(dstinfo, dst_coefs);
    if (keep_meta)
        jcopy_markers_execute(srcinfo, dstinfo, JCOPYOPT_ALL);
    jtransform_execute_transformation(srcinfo, dstinfo, src_coefs, &xopt);
    jpeg_finish_compress(dstinfo);
    rc = 0;

cleanup:
    if (fs != NULL) fclose(fs);
    if (fd != NULL) fclose(fd);
    if (dst_created) jpeg_destroy_compress(dstinfo);
    if (src_created) jpeg_destroy_decompress(srcinfo);
    free(jerr_d);
    free(jerr_s);
    free(dstinfo);
    free(srcinfo);
    return rc;
}

/* ---------- JNI entry points ---------- */

JNIEXPORT jintArray JNICALL
Java_com_amesingularity_snipjpeg_jni_NativeBridge_readInfo(JNIEnv *env, jclass clazz,
                                                           jstring path) {
    (void)clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p == NULL) return NULL;
    int result[8];
    int rc = do_read_info(p, result);
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (rc != 0) return NULL;
    jintArray arr = (*env)->NewIntArray(env, 8);
    if (arr == NULL) return NULL;
    (*env)->SetIntArrayRegion(env, arr, 0, 8, result);
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_amesingularity_snipjpeg_jni_NativeBridge_crop(JNIEnv *env, jclass clazz,
                                                       jstring jsrc, jstring jdst,
                                                       jint x, jint y,
                                                       jint w, jint h,
                                                       jboolean keep_meta) {
    (void)clazz;
    const char *src = (*env)->GetStringUTFChars(env, jsrc, NULL);
    const char *dst = (*env)->GetStringUTFChars(env, jdst, NULL);
    if (src == NULL || dst == NULL) {
        if (src != NULL) (*env)->ReleaseStringUTFChars(env, jsrc, src);
        if (dst != NULL) (*env)->ReleaseStringUTFChars(env, jdst, dst);
        return -2;
    }
    int rc = do_crop(src, dst, (int)x, (int)y, (int)w, (int)h, keep_meta ? 1 : 0);
    (*env)->ReleaseStringUTFChars(env, jsrc, src);
    (*env)->ReleaseStringUTFChars(env, jdst, dst);
    return rc;
}
