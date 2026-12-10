"""「蜗的徕卡」纯 numpy 风格引擎（无外部 LUT 文件，参数硬编码）。

六个风格：
  m9          徕卡 M9（M9 色彩矩阵 + 暗角）
  m10r        徕卡 M10-R（青绿清冷 + 暗角）
  m3          徕卡 M3（黑白）
  ccd         传奇 CCD（M9 色彩矩阵，无暗角）
  contemporary 当代经典（胶片粉）
  bw_film     黑白胶片（柔焦黑白）
"""

import numpy as np

# 徕卡 M9 色彩矩阵（cc15 弱矩阵，降低饱和、柔和色分离）
M9_CCM = np.array([
    [1.0664,  0.0051, -0.0715],
    [-0.0519, 1.2315, -0.1797],
    [0.1252, -0.4765, 1.3513]], dtype=np.float32)


def _apply_ccm(img):
    h, w, _ = img.shape
    flat = img.reshape(-1, 3)
    out = flat @ M9_CCM.T
    return np.clip(out, 0, 1).reshape(h, w, 3).astype(np.float32)


def _vignette(img, strength=0.5):
    h, w = img.shape[:2]
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    r = np.sqrt(((xx - w/2) / (w/2))**2 + ((yy - h/2) / (h/2))**2)
    vig = np.clip(1.0 - strength * np.clip(r, 0, 1)**1.5, 0.5, 1.0)
    return img * vig[..., None]


def _tone(img, gain=1.0, lift=0.0, gamma=1.0):
    out = img * gain + lift
    return np.clip(out, 0, 1) ** gamma


def _saturate(img, factor):
    gray = 0.2126*img[..., 0] + 0.7152*img[..., 1] + 0.0722*img[..., 2]
    return np.clip(gray[..., None] + (img - gray[..., None]) * factor, 0, 1)


def _to_gray(img):
    g = 0.2126*img[..., 0] + 0.7152*img[..., 1] + 0.0722*img[..., 2]
    return np.stack([g, g, g], axis=-1)


def _wb(img, r_gain=1.0, b_gain=1.0):
    out = img.copy()
    out[..., 0] *= r_gain
    out[..., 2] *= b_gain
    return np.clip(out, 0, 1)


def _soft_highlight(img, thresh=0.67, strength=0.5):
    gray = 0.299*img[..., 0] + 0.587*img[..., 1] + 0.114*img[..., 2]
    excess = np.clip(gray - thresh, 0, None)
    return np.clip(img - excess[..., None] * strength, 0, 1)


def _apply(style, img):
    if style == 'm9':
        out = _apply_ccm(img)
        out = _saturate(out, 0.9)
        return _vignette(out, 0.5)
    elif style == 'ccd':
        out = _apply_ccm(img)
        return _saturate(out, 0.92)
    elif style == 'contemporary':
        out = _wb(img, r_gain=0.97, b_gain=1.05)
        out = _saturate(out, 0.88)
        return _tone(out, gain=0.98, lift=0.02)
    elif style == 'm3':
        return _to_gray(img)
    elif style == 'm10r':
        out = _wb(img, r_gain=0.92, b_gain=1.08)
        out = _saturate(out, 0.8)
        return _vignette(out, 0.4)
    elif style == 'bw_film':
        bw = _to_gray(img)
        bw = _saturate(bw, 0.6)
        bw = _tone(bw, gain=1.2)
        return _soft_highlight(bw, 0.67, 0.5)
    return img


def apply_style_rgb(w, h, rgb_list, style):
    arr = np.array(rgb_list, dtype=np.float32).reshape(h, w, 3)
    out = _apply(style, arr)
    out8 = np.clip(out, 0, 1) * 255.0
    return [int(x) for x in out8.reshape(-1)]
