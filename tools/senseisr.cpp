#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include "cpu.h"
#include "gpu.h"
#include "mat.h"
#include "net.h"

namespace {

constexpr uint32_t kMagic = 0x52534953u; // "SISR"

struct Header {
    uint32_t magic;
    uint32_t width;
    uint32_t height;
};

static bool read_all(FILE* f, void* dst, size_t n) {
    uint8_t* p = static_cast<uint8_t*>(dst);
    size_t got = 0;
    while (got < n) {
        size_t r = std::fread(p + got, 1, n - got, f);
        if (r == 0) return false;
        got += r;
    }
    return true;
}

static bool write_all(FILE* f, const void* src, size_t n) {
    const uint8_t* p = static_cast<const uint8_t*>(src);
    size_t put = 0;
    while (put < n) {
        size_t w = std::fwrite(p + put, 1, n - put, f);
        if (w == 0) return false;
        put += w;
    }
    return true;
}

static bool run_inference(
    const char* param_path,
    const char* bin_path,
    int scale,
    int tile_size,
    int pad,
    bool use_vulkan,
    int w,
    int h,
    const std::vector<uint8_t>& in_rgb,
    std::vector<uint8_t>& out_rgb
) {
    ncnn::Net net;
    net.opt.lightmode = true;
    net.opt.use_vulkan_compute = use_vulkan;
    net.opt.use_fp16_packed = true;
    net.opt.use_fp16_storage = true;
    net.opt.use_fp16_arithmetic = use_vulkan;
    net.opt.use_packing_layout = true;
    net.opt.num_threads = std::max(1, ncnn::get_big_cpu_count());

    if (use_vulkan) {
        net.set_vulkan_device(0);
    }

    if (net.load_param(param_path) != 0 || net.load_model(bin_path) != 0) {
        std::fprintf(stderr, "Failed to load model (%s)\n", use_vulkan ? "vulkan" : "cpu");
        return false;
    }

    const int out_w = w * scale;
    const int out_h = h * scale;
    out_rgb.assign(static_cast<size_t>(out_w) * out_h * 3, 0);

    const int tiles_x = (w + tile_size - 1) / tile_size;
    const int tiles_y = (h + tile_size - 1) / tile_size;
    const int total_tiles = tiles_x * tiles_y;
    int done_tiles = 0;

    std::printf("BACKEND %s\n", use_vulkan ? "vulkan" : "cpu");
    std::printf("GRID %d %d %d\n", tiles_x, tiles_y, total_tiles);
    std::fflush(stdout);

    const float norm_vals[3] = {1.0f / 255.0f, 1.0f / 255.0f, 1.0f / 255.0f};
    std::vector<uint8_t> tile_in;

    for (int ty = 0; ty < tiles_y; ++ty) {
        for (int tx = 0; tx < tiles_x; ++tx) {
            const int x0 = tx * tile_size;
            const int y0 = ty * tile_size;
            const int cw = std::min(tile_size, w - x0);
            const int ch = std::min(tile_size, h - y0);

            const int px0 = x0 - pad;
            const int py0 = y0 - pad;
            const int pw = cw + pad * 2;
            const int ph = ch + pad * 2;

            tile_in.resize(static_cast<size_t>(pw) * ph * 3);
            for (int ry = 0; ry < ph; ++ry) {
                int sy = std::clamp(py0 + ry, 0, h - 1);
                const uint8_t* src_row = &in_rgb[static_cast<size_t>(sy) * w * 3];
                uint8_t* dst_row = &tile_in[static_cast<size_t>(ry) * pw * 3];
                for (int rx = 0; rx < pw; ++rx) {
                    int sx = std::clamp(px0 + rx, 0, w - 1);
                    dst_row[rx * 3 + 0] = src_row[sx * 3 + 0];
                    dst_row[rx * 3 + 1] = src_row[sx * 3 + 1];
                    dst_row[rx * 3 + 2] = src_row[sx * 3 + 2];
                }
            }

            ncnn::Mat in_mat = ncnn::Mat::from_pixels(tile_in.data(), ncnn::Mat::PIXEL_RGB, pw, ph);
            in_mat.substract_mean_normalize(nullptr, norm_vals);

            ncnn::Extractor ex = net.create_extractor();
            if (ex.input("data", in_mat) != 0) {
                std::fprintf(stderr, "Extractor input failed\n");
                return false;
            }
            ncnn::Mat out_mat;
            if (ex.extract("output", out_mat) != 0 || out_mat.empty()) {
                std::fprintf(stderr, "Extractor output failed\n");
                return false;
            }

            const int expected_w = pw * scale;
            const int expected_h = ph * scale;
            if (out_mat.w != expected_w || out_mat.h != expected_h || out_mat.c < 3) {
                std::fprintf(stderr, "Unexpected output shape %dx%dx%d (want %dx%dx3)\n",
                             out_mat.w, out_mat.h, out_mat.c, expected_w, expected_h);
                return false;
            }

            const float* ch_r = out_mat.channel(0);
            const float* ch_g = out_mat.channel(1);
            const float* ch_b = out_mat.channel(2);
            const int off_x = pad * scale;
            const int off_y = pad * scale;
            const int core_ow = cw * scale;
            const int core_oh = ch * scale;
            const int ox0 = x0 * scale;
            const int oy0 = y0 * scale;

            for (int ry = 0; ry < core_oh; ++ry) {
                const int sy = off_y + ry;
                const int row_base = sy * out_mat.w + off_x;
                uint8_t* dst = &out_rgb[(static_cast<size_t>(oy0 + ry) * out_w + ox0) * 3];
                for (int rx = 0; rx < core_ow; ++rx) {
                    const int si = row_base + rx;
                    int r = static_cast<int>(std::lround(std::clamp(ch_r[si], 0.0f, 1.0f) * 255.0f));
                    int g = static_cast<int>(std::lround(std::clamp(ch_g[si], 0.0f, 1.0f) * 255.0f));
                    int b = static_cast<int>(std::lround(std::clamp(ch_b[si], 0.0f, 1.0f) * 255.0f));
                    dst[rx * 3 + 0] = static_cast<uint8_t>(r);
                    dst[rx * 3 + 1] = static_cast<uint8_t>(g);
                    dst[rx * 3 + 2] = static_cast<uint8_t>(b);
                }
            }

            ++done_tiles;
            std::printf("TILE %d/%d\n", done_tiles, total_tiles);
            std::fflush(stdout);
        }
    }
    return true;
}

} // namespace

int main(int argc, char** argv) {
    if (argc < 8) {
        std::fprintf(stderr, "Usage: %s <param> <bin> <scale> <tile> <pad> <in.rgb> <out.rgb> [cpu|auto]\n", argv[0]);
        return 2;
    }

    const char* param_path = argv[1];
    const char* bin_path = argv[2];
    const int scale = std::atoi(argv[3]);
    const int req_tile = std::clamp(std::atoi(argv[4]), 32, 512);
    const int pad = std::clamp(std::atoi(argv[5]), 4, 32);
    const char* in_path = argv[6];
    const char* out_path = argv[7];
    const bool force_cpu = (argc >= 9 && std::strcmp(argv[8], "cpu") == 0);

    if (scale != 2 && scale != 4) {
        std::fprintf(stderr, "Unsupported scale %d\n", scale);
        return 3;
    }

    FILE* fin = std::fopen(in_path, "rb");
    if (!fin) {
        std::fprintf(stderr, "Cannot open input: %s\n", in_path);
        return 4;
    }
    Header hdr{};
    if (!read_all(fin, &hdr, sizeof(hdr)) || hdr.magic != kMagic || hdr.width == 0 || hdr.height == 0 || hdr.width > 4096 || hdr.height > 4096) {
        std::fclose(fin);
        std::fprintf(stderr, "Invalid SISR input header\n");
        return 5;
    }
    const size_t in_bytes = static_cast<size_t>(hdr.width) * hdr.height * 3;
    std::vector<uint8_t> in_rgb(in_bytes);
    if (!read_all(fin, in_rgb.data(), in_bytes)) {
        std::fclose(fin);
        std::fprintf(stderr, "Truncated SISR input data\n");
        return 6;
    }
    std::fclose(fin);

    auto t0 = std::chrono::steady_clock::now();
    std::vector<uint8_t> out_rgb;
    bool ok = false;

    if (!force_cpu) {
        if (ncnn::create_gpu_instance("/system/lib64/libvulkan.so") != 0) {
            ncnn::create_gpu_instance();
        }
        int gpus = ncnn::get_gpu_count();
        if (gpus > 0) {
            ok = run_inference(param_path, bin_path, scale, req_tile, pad, true,
                               static_cast<int>(hdr.width), static_cast<int>(hdr.height), in_rgb, out_rgb);
        }
        ncnn::destroy_gpu_instance();
    }

    if (!ok) {
        int cpu_tile = std::min(req_tile, 128);
        ok = run_inference(param_path, bin_path, scale, cpu_tile, pad, false,
                           static_cast<int>(hdr.width), static_cast<int>(hdr.height), in_rgb, out_rgb);
    }

    if (!ok) {
        std::fprintf(stderr, "Inference failed on both Vulkan and CPU\n");
        return 7;
    }

    FILE* fout = std::fopen(out_path, "wb");
    if (!fout) {
        std::fprintf(stderr, "Cannot open output: %s\n", out_path);
        return 8;
    }
    Header oh{kMagic, hdr.width * static_cast<uint32_t>(scale), hdr.height * static_cast<uint32_t>(scale)};
    bool wok = write_all(fout, &oh, sizeof(oh)) && write_all(fout, out_rgb.data(), out_rgb.size());
    std::fclose(fout);
    if (!wok) {
        std::fprintf(stderr, "Failed writing output\n");
        return 9;
    }

    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
    std::printf("DONE %u %u %lld\n", oh.width, oh.height, static_cast<long long>(ms));
    std::fflush(stdout);
    return 0;
}
