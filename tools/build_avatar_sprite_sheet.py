#!/usr/bin/env python3
"""
Build the transparent RGBA sprite sheet (`arq0n_avatar_sheet.png`) and metadata JSON
(`arq0n_avatar_config.json`) for the floating ARQ0N chibi `ar0x` companion avatar.

Input keyframes (chroma green #00FF00 background) are read from `/tmp/arq0n_sprites/`
or a custom `--input-dir`. Outputs:
  - android/app/src/main/res/drawable-nodpi/arq0n_avatar_sheet.png
  - android/app/src/main/res/raw/arq0n_avatar_config.json
  - /tmp/arq0n_sprites/preview_sheet.png (dark-background QA preview)
"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
from typing import Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter


FRAME_SIZE = 192
COLS = 6
ROWS = 10

# Pure dark void + glowing violet star palette (matches ARQ0N chibi ar0x)
STAR_CORE = (248, 232, 255)
STAR_MID = (196, 132, 255)
STAR_GLOW = (139, 92, 246)
AMBER_ACCENT = (229, 160, 36)
MINT_ACCENT = (167, 243, 208)


def remove_chroma_green(img: Image.Image) -> Image.Image:
    """Clean chroma-green keying with feathered alpha and edge green-despill."""
    rgba = np.array(img.convert("RGBA"), dtype=np.float32)
    r, g, b = rgba[:, :, 0], rgba[:, :, 1], rgba[:, :, 2]

    # Green dominance metric: high on pure #00FF00 and green anti-aliased fringe,
    # low/negative on obsidian black, lavender hair, and purple lace.
    max_rb = np.maximum(r, b)
    green_excess = g - max_rb

    # Soft alpha ramp:
    #   green_excess <= 18  -> opaque (1.0)
    #   green_excess >= 75  -> transparent (0.0)
    alpha = 1.0 - np.clip((green_excess - 18.0) / 57.0, 0.0, 1.0)

    # Extra guard: very bright neon green pixels even with slight compression noise
    neon_mask = (g > 180.0) & (green_excess > 12.0)
    alpha = np.where(neon_mask, np.minimum(alpha, np.clip((36.0 - green_excess) / 24.0, 0.0, 1.0)), alpha)

    # Edge despill: pull green back down to max(r, b) wherever green slightly bleeds
    spill = np.clip((g - max_rb) / 30.0, 0.0, 1.0)
    despilled_g = np.where(green_excess > 0.0, r * 0.48 + b * 0.52, g)
    rgba[:, :, 1] = g * (1.0 - spill * 0.92) + despilled_g * (spill * 0.92)

    # Also darken outer semi-transparent green halos slightly so lace stays purple-dark
    fringe = (alpha > 0.02) & (alpha < 0.85) & (green_excess > 6.0)
    rgba[:, :, 0] = np.where(fringe, r * 0.92 + 24.0 * 0.08, rgba[:, :, 0])
    rgba[:, :, 2] = np.where(fringe, b * 0.95 + 38.0 * 0.05, rgba[:, :, 2])

    # Remove tiny isolated alpha noise speckles
    a_u8 = np.clip(alpha * 255.0, 0, 255).astype(np.uint8)
    out = np.dstack([
        np.clip(rgba[:, :, 0], 0, 255).astype(np.uint8),
        np.clip(rgba[:, :, 1], 0, 255).astype(np.uint8),
        np.clip(rgba[:, :, 2], 0, 255).astype(np.uint8),
        a_u8,
    ])
    return Image.fromarray(out, mode="RGBA")


def draw_four_point_star(
    size: int,
    core_color: Tuple[int, int, int] = STAR_CORE,
    mid_color: Tuple[int, int, int] = STAR_MID,
    glow_color: Tuple[int, int, int] = STAR_GLOW,
    scale_x: float = 1.0,
    scale_y: float = 1.0,
    intensity: float = 1.0,
    angle_deg: float = 0.0,
) -> Image.Image:
    """Create a crisp glowing four-point ARQ0N star sprite."""
    s = size
    cx = cy = s / 2.0
    glow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)

    # Soft radial aura
    for rad_f, al in [(0.42, 0.22), (0.30, 0.36), (0.19, 0.52)]:
        rad = s * rad_f
        a = int(min(255, 255 * al * intensity))
        gd.ellipse((cx - rad, cy - rad, cx + rad, cy + rad), fill=(*glow_color, a))
    glow = glow.filter(ImageFilter.GaussianBlur(radius=max(1.5, s * 0.06)))

    def star_poly(rx: float, ry: float, pinch: float) -> list[Tuple[float, float]]:
        return [
            (cx, cy - ry),
            (cx + rx * pinch, cy - ry * pinch),
            (cx + rx, cy),
            (cx + rx * pinch, cy + ry * pinch),
            (cx, cy + ry),
            (cx - rx * pinch, cy + ry * pinch),
            (cx - rx, cy),
            (cx - rx * pinch, cy - ry * pinch),
        ]

    body = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    bd = ImageDraw.Draw(body)
    outer_pts = star_poly(s * 0.34 * scale_x, s * 0.44 * scale_y, 0.20)
    mid_pts = star_poly(s * 0.23 * scale_x, s * 0.31 * scale_y, 0.22)
    core_pts = star_poly(s * 0.11 * scale_x, s * 0.17 * scale_y, 0.26)
    bd.polygon(outer_pts, fill=(*glow_color, int(min(255, 220 * intensity))))
    bd.polygon(mid_pts, fill=(*mid_color, int(min(255, 245 * intensity))))
    bd.polygon(core_pts, fill=(*core_color, int(min(255, 255 * intensity))))

    combined = Image.alpha_composite(glow, body)
    if abs(angle_deg) > 0.1:
        combined = combined.rotate(angle_deg, resample=Image.Resampling.BICUBIC)
    return combined


def recenter_face_star(
    img: Image.Image,
    erase_box: Tuple[int, int, int, int],
    target_center: Tuple[int, int],
    star_size: int = 86,
    scale_y: float = 1.0,
    intensity: float = 1.0,
    angle_deg: float = 0.0,
) -> Image.Image:
    """
    Re-center the glowing purple 4-point star inside the solid black void face:
    1. Only touches bright-purple star/glow pixels inside `erase_box`, restoring
       them smoothly to the void-black face color while preserving lavender bangs.
    2. Stamps a crisp glowing 4-point star at `target_center`, masked strictly to
       the dark void-face region so foreground hair strands stay naturally in front!
    """
    arr = np.array(img.convert("RGBA"), dtype=np.float32)
    x0, y0, x1, y1 = erase_box

    roi = arr[y0:y1, x0:x1]
    r, g, b, a = roi[:, :, 0], roi[:, :, 1], roi[:, :, 2], roi[:, :, 3]

    # Void face interior: ONLY target the purple star + its glow inside the dark oval
    # Remove the old off-center star & its soft purple glow completely inside erase_box
    # while keeping solid grey-lavender hair strands untouched.
    lum = (r + g + b) / 3.0
    is_old_star_or_glow = (
        (a > 180)
        & (
            ((b - g) > 10.0)
            | (lum > 180.0)  # pure white star core
        )
    )
    # Only preserve neutral-lavender hair (high green AND low purple saturation)
    is_hair_strand = (g > 95.0) & ((b - g) < 28.0) & (lum < 185.0)
    final_erase = is_old_star_or_glow & (~is_hair_strand) & (a > 180)

    # Sample ambient void color from darkest quartile inside ROI
    lum = (r + g + b) / 3.0
    void_candidates = roi[(a > 220) & (lum < 32)]
    if len(void_candidates) > 20:
        void_rgb = np.median(void_candidates[:, :3], axis=0)
    else:
        void_rgb = np.array([14.0, 10.0, 18.0], dtype=np.float32)

    roi[:, :, 0] = np.where(final_erase, void_rgb[0], r)
    roi[:, :, 1] = np.where(final_erase, void_rgb[1], g)
    roi[:, :, 2] = np.where(final_erase, void_rgb[2], b)
    arr[y0:y1, x0:x1] = roi

    # Build centered star masked to the dark void face (hair strands stay in front!)
    base = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), mode="RGBA")
    star = draw_four_point_star(
        size=star_size,
        scale_y=scale_y,
        intensity=intensity,
        angle_deg=angle_deg,
    )
    tx = int(target_center[0] - star_size / 2)
    ty = int(target_center[1] - star_size / 2)

    # Create mask of dark void pixels where star may glow
    full_lum = (arr[:, :, 0] + arr[:, :, 1] + arr[:, :, 2]) / 3.0
    # Only allow painting inside the void face ellipse (around target_center)
    yy, xx = np.ogrid[: arr.shape[0], : arr.shape[1]]
    ell = (((xx - target_center[0]) / 78.0) ** 2 + ((yy - target_center[1]) / 66.0) ** 2) <= 1.0
    void_mask = ((full_lum < 48.0) & (arr[:, :, 3] > 200) & ell).astype(np.uint8) * 255
    void_mask_img = Image.fromarray(void_mask, mode="L").filter(ImageFilter.GaussianBlur(radius=1.0))

    star_layer = Image.new("RGBA", base.size, (0, 0, 0, 0))
    star_layer.paste(star, (tx, ty), star)

    # Restrict star alpha to void mask
    sl_arr = np.array(star_layer, dtype=np.float32)
    vm_arr = np.array(void_mask_img, dtype=np.float32) / 255.0
    sl_arr[:, :, 3] *= vm_arr
    star_masked = Image.fromarray(np.clip(sl_arr, 0, 255).astype(np.uint8), mode="RGBA")
    return Image.alpha_composite(base, star_masked)


def find_face_box_and_center(img: Image.Image, search_box: Tuple[int, int, int, int]) -> Tuple[int, int]:
    """Find centroid of the largest compact void-black face oval in `search_box`."""
    arr = np.array(img.convert("RGBA"), dtype=np.float32)
    x0, y0, x1, y1 = search_box
    roi = arr[y0:y1, x0:x1]
    lum = (roi[:, :, 0] + roi[:, :, 1] + roi[:, :, 2]) / 3.0
    # Dark void + existing purple star inside the face count together as the face mask
    b_minus_g = roi[:, :, 2] - roi[:, :, 1]
    face_px = (roi[:, :, 3] > 220) & ((lum < 34) | ((b_minus_g > 24) & (roi[:, :, 2] > 140)))
    # Erode slightly to ignore thin dark hairlines
    m = Image.fromarray((face_px.astype(np.uint8) * 255), mode="L").filter(ImageFilter.MinFilter(7))
    ys, xs = np.where(np.array(m) > 127)
    if len(xs) == 0:
        return ((x0 + x1) // 2, (y0 + y1) // 2)
    return (int(np.median(xs)) + x0, int(np.median(ys)) + y0)


def fit_to_frame(
    img: Image.Image,
    target_h: int = 166,
    frame_size: int = FRAME_SIZE,
    anchor_bottom: int = 180,
) -> Image.Image:
    """Crop tightly to alpha bbox, scale preserving aspect ratio (clamping width too), center on frame."""
    alpha = np.array(img)[:, :, 3]
    ys, xs = np.where(alpha > 20)
    if len(xs) == 0:
        return Image.new("RGBA", (frame_size, frame_size), (0, 0, 0, 0))
    crop = img.crop((int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1))
    cw, ch = crop.size
    max_w = frame_size - 16
    scale = min(target_h / max(1, ch), max_w / max(1, cw))
    nw, nh = max(1, int(round(cw * scale))), max(1, int(round(ch * scale)))
    resized = crop.resize((nw, nh), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (frame_size, frame_size), (0, 0, 0, 0))
    px = (frame_size - nw) // 2
    py = max(4, min(frame_size - nh - 2, anchor_bottom - nh))
    canvas.paste(resized, (px, py), resized)
    return canvas


def transform_frame(
    base: Image.Image,
    dx: float = 0.0,
    dy: float = 0.0,
    scale_x: float = 1.0,
    scale_y: float = 1.0,
    angle: float = 0.0,
    brightness: float = 1.0,
) -> Image.Image:
    """Smooth squash/stretch, tilt, float bob, and subtle brightness modulation."""
    s = base.size[0]
    nw = max(1, int(round(s * scale_x)))
    nh = max(1, int(round(s * scale_y)))
    scaled = base.resize((nw, nh), Image.Resampling.BICUBIC)
    if abs(angle) > 0.05:
        scaled = scaled.rotate(angle, resample=Image.Resampling.BICUBIC, expand=True)
    if abs(brightness - 1.0) > 0.01:
        rgb = ImageEnhance.Brightness(scaled.convert("RGB")).enhance(brightness)
        rgb.putalpha(scaled.split()[3])
        scaled = rgb
    out = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    # Anchor around bottom-center so squash/stretch feels bouncy and grounded
    ox = int(round((s - scaled.width) / 2.0 + dx))
    oy = int(round((s * 0.94 - scaled.height * 0.94) + dy))
    out.paste(scaled, (ox, oy), scaled)
    return out


def draw_sparkle(draw: ImageDraw.ImageDraw, x: float, y: float, r: float, color: Tuple[int, int, int, int]) -> None:
    pts = [
        (x, y - r),
        (x + r * 0.25, y - r * 0.25),
        (x + r, y),
        (x + r * 0.25, y + r * 0.25),
        (x, y + r),
        (x - r * 0.25, y + r * 0.25),
        (x - r, y),
        (x - r * 0.25, y - r * 0.25),
    ]
    draw.polygon(pts, fill=color)


def draw_petal(draw: ImageDraw.ImageDraw, x: float, y: float, r: float, color: Tuple[int, int, int, int]) -> None:
    draw.ellipse((x - r, y - r * 0.65, x + r, y + r * 0.65), fill=color)


def overlay_effects(frame: Image.Image, fn) -> Image.Image:
    fx = Image.new("RGBA", frame.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(fx)
    fn(draw, fx)
    return Image.alpha_composite(frame, fx)


def load_clean_keyframe(
    input_dir: Path,
    filename: str,
    recenter_star_spec: dict | None = None,
    target_h: int = 166,
) -> Image.Image:
    raw = Image.open(input_dir / filename)
    keyed = remove_chroma_green(raw)
    if recenter_star_spec:
        if "target_center" in recenter_star_spec:
            tc = recenter_star_spec["target_center"]
        else:
            tc = find_face_box_and_center(keyed, recenter_star_spec["search_box"])
        keyed = recenter_face_star(
            keyed,
            erase_box=recenter_star_spec["erase_box"],
            target_center=tc,
            star_size=recenter_star_spec.get("star_size", 88),
            scale_y=recenter_star_spec.get("scale_y", 1.0),
            intensity=recenter_star_spec.get("intensity", 1.0),
            angle_deg=recenter_star_spec.get("angle_deg", 0.0),
        )
    return fit_to_frame(keyed, target_h=target_h)


def build_sheet(input_dir: Path, out_png: Path, out_json: Path, preview_png: Path) -> None:
    # Load all 8 master poses. First 4 already have native centered void stars;
    # last 4 get cleanly re-centered stars inside their solid black void faces.
    idle = load_clean_keyframe(input_dir, "kf_idle.png", target_h=168)
    peek = load_clean_keyframe(input_dir, "kf_peek_wave.png", target_h=170)
    tap1 = load_clean_keyframe(input_dir, "kf_tap_cute.png", target_h=164)
    think = load_clean_keyframe(input_dir, "kf_thinking.png", target_h=168)

    tap2 = load_clean_keyframe(
        input_dir,
        "kf_tap_shy.png",
        recenter_star_spec={
            "erase_box": (636, 224, 682, 282),
            "target_center": (692, 240),
            "star_size": 78,
            "angle_deg": 4.0,
        },
        target_h=160,
    )
    exec_pose = load_clean_keyframe(
        input_dir,
        "kf_executing.png",
        recenter_star_spec={
            "erase_box": (688, 210, 748, 286),
            "target_center": (688, 250),
            "star_size": 84,
            "intensity": 1.15,
        },
        target_h=152,
    )
    done_pose = load_clean_keyframe(
        input_dir,
        "kf_completed.png",
        recenter_star_spec={
            "erase_box": (678, 198, 760, 288),
            "target_center": (694, 248),
            "star_size": 86,
            "intensity": 1.18,
        },
        target_h=156,
    )
    sleep_pose = load_clean_keyframe(
        input_dir,
        "kf_sleep.png",
        recenter_star_spec={
            "erase_box": (764, 294, 838, 374),
            "target_center": (756, 336),
            "star_size": 84,
            "scale_y": 0.65,
            "intensity": 0.90,
        },
        target_h=140,
    )

    rows_frames: list[list[Image.Image]] = []

    # Row 0: PEEK_IN (slide up & wave bounce from corner)
    row = []
    specs_peek = [
        (0, 74, 0.88, 1.10, -10),
        (0, 34, 1.06, 0.94, 6),
        (0, -8, 0.96, 1.05, -4),
        (0, -2, 1.02, 0.98, 2),
        (0, -4, 1.00, 1.00, -1),
        (0, 0, 1.00, 1.00, 0),
    ]
    for i, (dx, dy, sx, sy, ang) in enumerate(specs_peek):
        fr = transform_frame(peek, dx, dy, sx, sy, ang, brightness=1.0 + (0.08 if i == 2 else 0.0))
        if i in (2, 3, 4):
            def _fx(d, _, ii=i):
                a = 230 if ii == 3 else 150
                draw_sparkle(d, 152, 46 - (ii - 2) * 6, 9 if ii == 3 else 6, (*STAR_MID, a))
                draw_sparkle(d, 38, 60 - (ii - 2) * 4, 6, (*STAR_CORE, a - 30))
            fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 1: IDLE (calm breathing float + soft star sparkle)
    row = []
    for i in range(COLS):
        t = (i / COLS) * math.tau
        dy = math.sin(t) * 4.5
        sx = 1.0 + math.sin(t) * 0.015
        sy = 1.0 - math.sin(t) * 0.015
        ang = math.cos(t) * 1.4
        fr = transform_frame(idle, 0, dy, sx, sy, ang, brightness=1.0 + 0.04 * math.sin(t))
        if i in (1, 2, 4):
            def _fx(d, _, ii=i):
                if ii in (1, 2):
                    draw_sparkle(d, 148, 52 - (ii - 1) * 8, 5.5, (*STAR_MID, 170))
                else:
                    draw_sparkle(d, 44, 72, 4.5, (*STAR_CORE, 145))
            fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 2: TAP_CUTE_1 (joyful hands-clasped bounce + purple sparkles & tiny hearts/petals)
    row = []
    specs_tap1 = [
        (0, 6, 1.08, 0.90, -2),
        (0, -14, 0.94, 1.08, 3),
        (0, -10, 1.04, 0.96, -3),
        (0, -2, 0.98, 1.03, 2),
        (0, -5, 1.02, 0.98, -1),
        (0, 0, 1.00, 1.00, 0),
    ]
    for i, (dx, dy, sx, sy, ang) in enumerate(specs_tap1):
        fr = transform_frame(tap1, dx, dy, sx, sy, ang, brightness=1.06 if i in (1, 2) else 1.0)
        def _fx(d, _, ii=i):
            lift = ii * 6
            al = max(0, 240 - ii * 28)
            draw_sparkle(d, 42 - ii * 2, 74 - lift, 7.5 - ii * 0.5, (*STAR_CORE, al))
            draw_sparkle(d, 150 + ii * 2, 68 - lift, 8.0 - ii * 0.5, (*STAR_MID, al))
            draw_petal(d, 56, 48 - lift * 0.7, 5, (216, 180, 254, al))
            draw_petal(d, 138, 44 - lift * 0.8, 4.5, (244, 182, 232, al))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 3: TAP_CUTE_2 (shy giggle head-tilt wiggle + lavender flower sparkles)
    row = []
    specs_tap2 = [
        (-2, 4, 1.04, 0.96, -5),
        (3, -8, 0.97, 1.04, 6),
        (-3, -6, 1.02, 0.98, -6),
        (2, -4, 0.99, 1.02, 4),
        (-1, -1, 1.01, 0.99, -2),
        (0, 0, 1.00, 1.00, 0),
    ]
    for i, (dx, dy, sx, sy, ang) in enumerate(specs_tap2):
        fr = transform_frame(tap2, dx, dy, sx, sy, ang, brightness=1.04)
        def _fx(d, _, ii=i):
            al = int(215 * (1.0 - ii * 0.12))
            draw_sparkle(d, 146, 62 - ii * 5, 6.5, (*STAR_MID, al))
            draw_petal(d, 44, 88 - ii * 6, 4.5, (216, 180, 254, al))
            if ii in (1, 2, 3):
                draw_sparkle(d, 130, 42 - ii * 3, 5, (*STAR_CORE, al))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 4: LISTENING (alert wave + pulsing violet acoustic arcs)
    row = []
    for i in range(COLS):
        t = (i / COLS) * math.tau
        dy = math.sin(t) * 3.5 - 2
        ang = math.sin(t) * 2.5
        fr = transform_frame(peek, 0, dy, 1.0, 1.0 + math.sin(t) * 0.02, ang, brightness=1.04)
        def _fx(d, _, ii=i):
            for ring in range(2):
                phase = (ii / COLS + ring * 0.5) % 1.0
                rad = 14 + phase * 22
                al = int((1.0 - phase) * 220)
                d.ellipse((150 - rad, 56 - rad, 150 + rad, 56 + rad), outline=(*STAR_MID, al), width=2)
            draw_sparkle(d, 150, 56, 6, (*STAR_CORE, 230))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 5: THINKING (thoughtful pose + 3 animated orbiting dots)
    row = []
    for i in range(COLS):
        t = (i / COLS) * math.tau
        dy = math.sin(t) * 3.0
        ang = math.sin(t) * 2.2 - 1.0
        fr = transform_frame(think, 0, dy, 1.0, 1.0, ang)
        def _fx(d, _, ii=i):
            active = ii % 3
            for k in range(3):
                bx = 138 + k * 14
                by = 48 - (4 if k == active else 0)
                rr = 5 if k == active else 3.5
                al = 240 if k == active else 120
                d.ellipse((bx - rr, by - rr, bx + rr, by + rr), fill=(*STAR_MID, al))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 6: EXECUTING (magical planet pose + orbiting lavender/cyan star particles)
    row = []
    for i in range(COLS):
        t = (i / COLS) * math.tau
        dy = math.sin(t) * 5.0 - 2
        ang = math.cos(t) * 2.0
        fr = transform_frame(exec_pose, 0, dy, 1.01, 0.99 + math.sin(t) * 0.02, ang, brightness=1.06)
        def _fx(d, _, tt=t):
            for k in range(3):
                ang_k = tt + k * (math.tau / 3.0)
                px = 148 + math.cos(ang_k) * 22
                py = 88 + math.sin(ang_k) * 10
                draw_sparkle(d, px, py, 5.5 if k == 0 else 4, (*STAR_CORE, 225))
            draw_sparkle(d, 38, 60 + math.sin(tt) * 8, 5, (*STAR_MID, 175))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 7: AWAITING_CONFIRM (gentle nod + amber alert ring badge)
    row = []
    for i in range(COLS):
        t = (i / COLS) * math.tau
        dy = math.sin(t) * 2.5
        ang = math.sin(t * 2) * 1.6
        fr = transform_frame(think, 0, dy, 1.0, 1.0, ang)
        def _fx(d, _, tt=t):
            pulse = 0.5 + 0.5 * math.sin(tt)
            r = 12 + pulse * 5
            d.ellipse((150 - r, 46 - r, 150 + r, 46 + r), outline=(*AMBER_ACCENT, int(110 + 120 * pulse)), width=3)
            d.ellipse((150 - 7, 46 - 7, 150 + 7, 46 + 7), fill=(*AMBER_ACCENT, 235))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 8: COMPLETED (joyful jump celebration + star confetti burst)
    row = []
    specs_done = [
        (0, 6, 1.07, 0.93, 0),
        (0, -10, 0.94, 1.06, -2.5),
        (0, -7, 1.03, 0.97, 2.5),
        (0, -3, 0.98, 1.02, -1.5),
        (0, -1, 1.01, 0.99, 1),
        (0, 0, 1.00, 1.00, 0),
    ]
    for i, (dx, dy, sx, sy, ang) in enumerate(specs_done):
        fr = transform_frame(done_pose, dx, dy, sx, sy, ang, brightness=1.08 if i in (1, 2) else 1.02)
        def _fx(d, _, ii=i):
            spread = 12 + ii * 11
            al = max(0, 245 - ii * 32)
            draw_sparkle(d, 96 - spread, 48 - ii * 4, 8 - ii * 0.5, (*MINT_ACCENT, al))
            draw_sparkle(d, 96 + spread, 48 - ii * 4, 8 - ii * 0.5, (*AMBER_ACCENT, al))
            draw_sparkle(d, 96 - spread * 0.65, 28 - ii * 3, 6, (*STAR_CORE, al))
            draw_sparkle(d, 96 + spread * 0.65, 28 - ii * 3, 6, (*STAR_MID, al))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Row 9: FAILED / TUCK_OUT (cozy sleepy nap + gently rising soft dots/crescents)
    row = []
    for i in range(COLS):
        t = (i / COLS) * math.tau
        dy = 6 + math.sin(t) * 4.5
        ang = math.sin(t) * 1.8 - 2.0
        fr = transform_frame(sleep_pose, 0, dy, 1.01 + math.sin(t) * 0.012, 0.99 - math.sin(t) * 0.012, ang, brightness=0.95)
        def _fx(d, _, ii=i):
            rise = ii * 8
            al = max(0, 215 - ii * 28)
            d.text((132 + ii * 3, 72 - rise), "z", fill=(*STAR_MID, al))
            if ii >= 2:
                d.text((146 + (ii - 2) * 3, 56 - rise * 0.6), "Z", fill=(*STAR_CORE, max(0, al - 30)))
        fr = overlay_effects(fr, _fx)
        row.append(fr)
    rows_frames.append(row)

    # Assemble full RGBA sprite sheet
    sheet = Image.new("RGBA", (COLS * FRAME_SIZE, ROWS * FRAME_SIZE), (0, 0, 0, 0))
    for r_idx, frames in enumerate(rows_frames):
        for c_idx, fr in enumerate(frames):
            sheet.paste(fr, (c_idx * FRAME_SIZE, r_idx * FRAME_SIZE), fr)

    out_png.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_png, format="PNG", optimize=True)

    # Dark-background QA preview with subtle cell dividers
    preview = Image.new("RGBA", sheet.size, (18, 18, 24, 255))
    preview.alpha_composite(sheet)
    pd = ImageDraw.Draw(preview)
    row_labels = [
        "PEEK_IN",
        "IDLE",
        "TAP_CUTE_1",
        "TAP_CUTE_2",
        "LISTENING",
        "THINKING",
        "EXECUTING",
        "CONFIRM",
        "COMPLETED",
        "SLEEP/FAIL",
    ]
    for r_idx, label in enumerate(row_labels):
        y = r_idx * FRAME_SIZE
        pd.line((0, y, sheet.width, y), fill=(65, 58, 86, 255), width=1)
        pd.text((6, y + 6), label, fill=(216, 180, 254, 255))
    preview_png.parent.mkdir(parents=True, exist_ok=True)
    preview.save(preview_png, format="PNG")

    config = {
        "version": 1,
        "character": "ar0x-chibi",
        "spriteResource": "arq0n_avatar_sheet",
        "frameWidth": FRAME_SIZE,
        "frameHeight": FRAME_SIZE,
        "columns": COLS,
        "rows": ROWS,
        "defaultCorner": "bottom_right",
        "accentColor": "#A78BFA",
        "confirmColor": "#E5A024",
        "states": {
            "PEEK_IN":          {"row": 0, "frames": 6, "fps": 12, "loop": False, "next": "LISTENING"},
            "IDLE":             {"row": 1, "frames": 6, "fps": 7,  "loop": True},
            "TAP_CUTE_1":       {"row": 2, "frames": 6, "fps": 12, "loop": False, "next": "IDLE"},
            "TAP_CUTE_2":       {"row": 3, "frames": 6, "fps": 12, "loop": False, "next": "IDLE"},
            "LISTENING":        {"row": 4, "frames": 6, "fps": 10, "loop": True},
            "PROCESSING":       {"row": 5, "frames": 6, "fps": 10, "loop": True},
            "THINKING":         {"row": 5, "frames": 6, "fps": 9,  "loop": True},
            "EXECUTING":        {"row": 6, "frames": 6, "fps": 12, "loop": True},
            "AWAITING_CONFIRM": {"row": 7, "frames": 6, "fps": 8,  "loop": True},
            "COMPLETED":        {"row": 8, "frames": 6, "fps": 12, "loop": False, "next": "IDLE"},
            "FAILED":           {"row": 9, "frames": 6, "fps": 6,  "loop": True},
            "TUCK_OUT":         {"row": 9, "frames": 6, "fps": 8,  "loop": False},
        },
    }
    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(config, indent=2) + "\n", encoding="utf-8")

    print(f"Wrote sprite sheet: {out_png} ({sheet.size[0]}x{sheet.size[1]}, {out_png.stat().st_size // 1024} KB)")
    print(f"Wrote config JSON : {out_json}")
    print(f"Wrote QA preview  : {preview_png}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input-dir", type=Path, default=Path("/tmp/arq0n_sprites"))
    parser.add_argument(
        "--out-png",
        type=Path,
        default=Path("android/app/src/main/res/drawable-nodpi/arq0n_avatar_sheet.png"),
    )
    parser.add_argument(
        "--out-json",
        type=Path,
        default=Path("android/app/src/main/res/raw/arq0n_avatar_config.json"),
    )
    parser.add_argument(
        "--preview",
        type=Path,
        default=Path("/tmp/arq0n_sprites/preview_sheet.png"),
    )
    args = parser.parse_args()
    build_sheet(args.input_dir, args.out_png, args.out_json, args.preview)


if __name__ == "__main__":
    main()
