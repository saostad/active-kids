#pragma once

#include <stdint.h>

// Tensor shape of the bundled model: [1, 3, 640, 640].
enum { YOLO_EDGE = 640 };

static inline int pixel_index(float coordinate, int limit) {
    return coordinate < 0 ? 0 : coordinate >= limit ? limit - 1 : (int)coordinate;
}

// CameraX supplies opaque RGBA. Sample the upright, letterboxed image directly
// into three planar RGB channels, without copying the bitmap to an ARGB array.
static inline void pack_pose_pixels(const uint8_t *rgba, int width, int height, int stride,
                                    int rotation, float scale, float pad_x, float pad_y,
                                    float *restrict out) {
    const int swapped = rotation == 90 || rotation == 270;
    const int w = swapped ? height : width, h = swapped ? width : height;
    const int x0 = (int)pad_x, y0 = (int)pad_y;
    const int x1 = (int)(pad_x + w * scale), y1 = (int)(pad_y + h * scale);
    const float inv = 1.f / scale;
    float *green = out + YOLO_EDGE * YOLO_EDGE, *blue = green + YOLO_EDGE * YOLO_EDGE;
    float normalized[256];
    for (int i = 0; i < 256; i++) normalized[i] = i / 255.f;

    // Separable rotation + nearest-neighbor coordinates: compute each column only once.
    int column[YOLO_EDGE];
    for (int x = 0; x < YOLO_EDGE; x++) {
        int u = pixel_index((x - pad_x) * inv, w);
        if (rotation == 90 || rotation == 180) u = w - 1 - u;
        column[x] = u * (swapped ? stride : 4);
    }
    for (int y = 0; y < YOLO_EDGE; y++) {
        int v = pixel_index((y - pad_y) * inv, h);
        if (rotation == 180 || rotation == 270) v = h - 1 - v;
        const uint8_t *row = rgba + v * (swapped ? 4 : stride);
        for (int x = 0; x < YOLO_EDGE; x++) {
            const int i = y * YOLO_EDGE + x;
            if (y < y0 || y >= y1 || x < x0 || x >= x1) {
                out[i] = green[i] = blue[i] = 114.f / 255.f;
            } else {
                const uint8_t *pixel = row + column[x];
                out[i] = normalized[pixel[0]];
                green[i] = normalized[pixel[1]];
                blue[i] = normalized[pixel[2]];
            }
        }
    }
}
