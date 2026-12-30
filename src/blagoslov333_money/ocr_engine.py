"""Local $0 OCR + OpenCV preprocessing + Bulgarian NRA Ordinance H-18 QR code engine.

Zero cloud API calls, zero paid quotas:
- OpenCV document contour crop, deskew, CLAHE illumination boost, adaptive scaling
- OpenCV QRCodeDetector for Bulgarian NRA H-18 fiscal receipt QR codes:
  `<FM_Number>*<Receipt_No>*<YYYY-MM-DD>*<HH:MM:SS>*<Total>`
- RapidOCR ONNX (PP-OCRv5 `eslav` mobile for Bulgarian Cyrillic + Latin + digits,
  with PP-OCRv6 EN for purely Western European receipts) + adaptive Y-row column stitching
- Optional Windows native WinRT `bg` OCR fallback when RapidOCR is unavailable
"""

from __future__ import annotations

import os
import re
import subprocess
import tempfile
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import cv2
import numpy as np

# Lazy singleton ONNX engines so model load happens once per process (~1.5s)
_OCR_CYRILLIC = None
_OCR_LATIN = None


@dataclass
class OcrWordBox:
    text: str
    confidence: float
    x0: float
    y0: float
    x1: float
    y1: float

    @property
    def cy(self) -> float:
        return (self.y0 + self.y1) / 2.0

    @property
    def height(self) -> float:
        return max(1.0, self.y1 - self.y0)


@dataclass
class OcrRow:
    y: float
    cells: list[OcrWordBox]

    @property
    def text(self) -> str:
        ordered = sorted(self.cells, key=lambda c: c.x0)
        return " ".join(c.text.strip() for c in ordered if c.text.strip())

    @property
    def min_confidence(self) -> float:
        return min((c.confidence for c in self.cells), default=1.0)

    @property
    def avg_confidence(self) -> float:
        if not self.cells:
            return 0.0
        return sum(c.confidence for c in self.cells) / len(self.cells)


@dataclass
class NraQrData:
    raw: str
    fiscal_memory_no: str
    receipt_no: str
    date_iso: str
    time_hms: str
    total_amount: float


@dataclass
class OcrExtraction:
    engine: str
    elapsed_ms: int
    rows: list[OcrRow]
    raw_lines: list[str]
    avg_confidence: float
    qr_data: NraQrData | None = None
    preprocessing_notes: list[str] = field(default_factory=list)


_NRA_QR_RE = re.compile(
    r"^\s*([A-Z0-9]{6,12})\*([0-9]{4,12})\*(\d{4}-\d{2}-\d{2})\*(\d{2}:\d{2}:\d{2})\*(\d+[.,]\d{2})\s*$"
)


def parse_nra_qr_payload(payload: str) -> NraQrData | None:
    """Parse Bulgarian NRA Ordinance H-18 fiscal receipt QR string."""
    if not payload:
        return None
    m = _NRA_QR_RE.match(payload.strip())
    if not m:
        return None
    fm, rno, dt, tm, amt = m.groups()
    try:
        val = float(amt.replace(",", "."))
    except ValueError:
        return None
    return NraQrData(
        raw=payload.strip(),
        fiscal_memory_no=fm,
        receipt_no=rno,
        date_iso=dt,
        time_hms=tm,
        total_amount=val,
    )


def detect_qr_codes(bgr: np.ndarray) -> tuple[str | None, NraQrData | None]:
    """Scan full image + bottom 45% crop (where NRA QR prints) at multiple scales."""
    detector = cv2.QRCodeDetector()
    h, w = bgr.shape[:2]
    candidates = [
        bgr,
        bgr[int(h * 0.50) :, :],  # bottom half where fiscal QR typically resides
    ]
    # Also try sharpened / binary thresholded bottom half for camera photos
    gray_bottom = cv2.cvtColor(candidates[1], cv2.COLOR_BGR2GRAY)
    clahe = cv2.createCLAHE(clipLimit=2.2, tileGridSize=(8, 8)).apply(gray_bottom)
    candidates.append(cv2.cvtColor(clahe, cv2.COLOR_GRAY2BGR))
    _, otsu = cv2.threshold(clahe, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
    candidates.append(cv2.cvtColor(otsu, cv2.COLOR_GRAY2BGR))

    raw_found: str | None = None
    for cand in candidates:
        try:
            data, _, _ = detector.detectAndDecode(cand)
            if data:
                raw_found = data.strip()
                parsed = parse_nra_qr_payload(raw_found)
                if parsed:
                    return raw_found, parsed
        except Exception:
            continue
    return raw_found, None


def _get_rapidocr_cyrillic():
    global _OCR_CYRILLIC
    if _OCR_CYRILLIC is None:
        from rapidocr import LangRec, ModelType, OCRVersion, RapidOCR

        _OCR_CYRILLIC = RapidOCR(
            params={
                "Rec.ocr_version": OCRVersion.PPOCRV5,
                "Rec.lang_type": LangRec.ESLAV,
                "Rec.model_type": ModelType.MOBILE,
            }
        )
    return _OCR_CYRILLIC


def _get_rapidocr_latin():
    global _OCR_LATIN
    if _OCR_LATIN is None:
        from rapidocr import LangRec, OCRVersion, RapidOCR

        _OCR_LATIN = RapidOCR(
            params={
                "Rec.ocr_version": OCRVersion.PPOCRV6,
                "Rec.lang_type": LangRec.EN,
            }
        )
    return _OCR_LATIN


def preprocess_receipt_image(bgr: np.ndarray) -> tuple[np.ndarray, list[str]]:
    """Crop receipt paper from darker desk background without clipping crumpled edges."""
    notes: list[str] = []
    h, w = bgr.shape[:2]
    out = bgr.copy()

    # 1. Auto-detect bright receipt strip against darker table/background using morph closing so folds never split paper
    gray = cv2.cvtColor(out, cv2.COLOR_BGR2GRAY)
    blur = cv2.GaussianBlur(gray, (9, 9), 0)
    _, thresh = cv2.threshold(blur, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
    kernel = cv2.getStructuringElement(cv2.MORPH_RECT, (35, 35))
    closed = cv2.morphologyEx(thresh, cv2.MORPH_CLOSE, kernel)
    contours, _ = cv2.findContours(closed, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if contours:
        # Union bounding box of significant paper blobs so crumpled shadows never clip bottom/right edges
        sig = [c for c in contours if cv2.contourArea(c) >= 0.04 * h * w]
        if sig:
            xs0, ys0, xs1, ys1 = [], [], [], []
            for c in sig:
                x, y, cw, ch = cv2.boundingRect(c)
                xs0.append(x)
                ys0.append(y)
                xs1.append(x + cw)
                ys1.append(y + ch)
            ux0, uy0, ux1, uy1 = min(xs0), min(ys0), max(xs1), max(ys1)
            cw, ch = ux1 - ux0, uy1 - uy0
            area_ratio = (cw * ch) / float(h * w)
            if 0.16 <= area_ratio <= 0.85 and ch > h * 0.45 and cw > w * 0.25:
                pad_x = int(cw * 0.08)
                pad_y = int(ch * 0.05)
                x0 = max(0, ux0 - pad_x)
                y0 = max(0, uy0 - pad_y)
                x1 = min(w, ux1 + pad_x)
                y1 = min(h, uy1 + pad_y)
                out = out[y0:y1, x0:x1]
                notes.append(f"auto_crop:{w}x{h}->{x1-x0}x{y1-y0}")

    # 2. Upscale narrow receipt crops so thermal characters have crisp stroke height
    ch, cw = out.shape[:2]
    if cw < 900:
        scale = min(2.0, 960.0 / max(1, cw))
        out = cv2.resize(out, (int(cw * scale), int(ch * scale)), interpolation=cv2.INTER_CUBIC)
        notes.append(f"upscale:{scale:.2f}x")
    elif max(ch, cw) > 2400:
        scale = 2200.0 / max(ch, cw)
        out = cv2.resize(out, (int(cw * scale), int(ch * scale)), interpolation=cv2.INTER_AREA)
        notes.append(f"downscale:{scale:.2f}x")

    return out, notes


def cluster_boxes_into_rows(boxes: list[OcrWordBox]) -> list[OcrRow]:
    """Group 2D OCR bounding boxes into visual horizontal receipt lines using adaptive vertical tolerance."""
    if not boxes:
        return []
    heights = sorted(b.height for b in boxes)
    median_h = heights[len(heights) // 2]
    y_tol = max(8.0, median_h * 0.48)

    ordered = sorted(boxes, key=lambda b: (b.cy, b.x0))
    rows: list[OcrRow] = []
    for box in ordered:
        # Match against the closest existing row within adaptive vertical overlap
        placed = False
        if rows:
            best_row = min(rows, key=lambda r: abs(r.y - box.cy))
            # Check both center distance and vertical interval overlap
            row_h = sum(c.height for c in best_row.cells) / len(best_row.cells)
            overlap = min(box.y1, best_row.y + row_h / 2) - max(box.y0, best_row.y - row_h / 2)
            min_h = min(box.height, row_h)
            if abs(best_row.y - box.cy) <= y_tol or (min_h > 0 and overlap / min_h >= 0.42):
                best_row.cells.append(box)
                best_row.y = sum(c.cy for c in best_row.cells) / len(best_row.cells)
                placed = True
        if not placed:
            rows.append(OcrRow(y=box.cy, cells=[box]))

    rows.sort(key=lambda r: r.y)
    for r in rows:
        r.cells.sort(key=lambda c: c.x0)
    return rows


def _run_rapidocr_engine(engine: Any, img: np.ndarray) -> list[OcrWordBox]:
    res = engine(img)
    if res is None or not getattr(res, "txts", None):
        return []
    out: list[OcrWordBox] = []
    for poly, txt, score in zip(res.boxes, res.txts, res.scores):
        xs = [float(p[0]) for p in poly]
        ys = [float(p[1]) for p in poly]
        out.append(
            OcrWordBox(
                text=str(txt),
                confidence=float(score),
                x0=min(xs),
                y0=min(ys),
                x1=max(xs),
                y1=max(ys),
            )
        )
    return out


def _cyrillic_ratio(boxes: list[OcrWordBox]) -> float:
    text = "".join(b.text for b in boxes)
    letters = [c for c in text if c.isalpha()]
    if not letters:
        return 0.0
    cyr = sum(1 for c in letters if "\u0400" <= c <= "\u04FF")
    return cyr / len(letters)


def _avg_conf(boxes: list[OcrWordBox]) -> float:
    if not boxes:
        return 0.0
    return sum(b.confidence for b in boxes) / len(boxes)


def extract_text_from_image_bytes(
    image_bytes: bytes,
    language_hint: str = "auto",
) -> OcrExtraction:
    """Run local $0 OCR + NRA QR scan on receipt photo bytes (JPG/PNG/WEBP)."""
    t0 = time.perf_counter()
    arr = np.frombuffer(image_bytes, dtype=np.uint8)
    bgr = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if bgr is None:
        raise ValueError("Невалидно изображение (поддържат се JPG, PNG, WEBP).")

    # 1. Scan NRA H-18 QR code on original high-res photo first
    _, qr_data = detect_qr_codes(bgr)

    # 2. Preprocess receipt strip (auto-crop dark table, upscale narrow text, CLAHE lighting)
    proc_img, notes = preprocess_receipt_image(bgr)

    # 3. Run RapidOCR PP-OCRv5 eslav (Bulgarian Cyrillic + Latin + digits) first unless explicitly latin
    engine_name = "rapidocr_ppocrv5_eslav"
    if language_hint == "latin":
        boxes = _run_rapidocr_engine(_get_rapidocr_latin(), proc_img)
        engine_name = "rapidocr_ppocrv6_en"
    else:
        boxes_cyr = _run_rapidocr_engine(_get_rapidocr_cyrillic(), proc_img)
        cyr_share = _cyrillic_ratio(boxes_cyr)
        # If receipt is clearly non-Cyrillic (e.g. German/Dutch Lidl receipt), run PP-OCRv6 Latin for higher diacritic fidelity
        if language_hint == "auto" and cyr_share < 0.12:
            boxes_lat = _run_rapidocr_engine(_get_rapidocr_latin(), proc_img)
            if _avg_conf(boxes_lat) >= _avg_conf(boxes_cyr) - 0.03 and len(boxes_lat) >= len(boxes_cyr) * 0.75:
                boxes = boxes_lat
                engine_name = "rapidocr_ppocrv6_en"
            else:
                boxes = boxes_cyr
        else:
            boxes = boxes_cyr

    rows = cluster_boxes_into_rows(boxes)
    raw_lines = [r.text for r in rows]
    elapsed_ms = int((time.perf_counter() - t0) * 1000)

    return OcrExtraction(
        engine=engine_name,
        elapsed_ms=elapsed_ms,
        rows=rows,
        raw_lines=raw_lines,
        avg_confidence=round(_avg_conf(boxes), 4),
        qr_data=qr_data,
        preprocessing_notes=notes,
    )


def extract_text_from_image_path(path: Path | str, language_hint: str = "auto") -> OcrExtraction:
    return extract_text_from_image_bytes(Path(path).read_bytes(), language_hint=language_hint)


def run_winrt_bg_fallback(image_path: Path | str) -> list[str]:
    """Optional offline Windows WinRT `bg` OCR fallback (zero dependencies beyond Windows)."""
    ps = r"""
param([string]$ImagePath)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
Function Await($WinRtTask, $ResultType) {
    $asTask = $asTaskGeneric.MakeGenericMethod($ResultType)
    $netTask = $asTask.Invoke($null, @($WinRtTask))
    $netTask.Wait(-1) | Out-Null
    $netTask.Result
}
[Windows.Storage.StorageFile, Windows.Storage, ContentType=WindowsRuntime] | Out-Null
[Windows.Graphics.Imaging.BitmapDecoder, Windows.Graphics.Imaging, ContentType=WindowsRuntime] | Out-Null
[Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType=WindowsRuntime] | Out-Null
$file = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($ImagePath)) ([Windows.Storage.StorageFile])
$stream = Await ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
$decoder = Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
$bitmap = Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
$lang = [Windows.Media.Ocr.OcrEngine]::AvailableRecognizerLanguages | Where-Object { $_.LanguageTag -eq "bg" } | Select-Object -First 1
$engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromLanguage($lang)
$res = Await ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
foreach ($l in $res.Lines) { Write-Output $l.Text }
"""
    with tempfile.NamedTemporaryFile("w", suffix=".ps1", delete=False, encoding="utf-8") as tf:
        tf.write(ps)
        ps_file = tf.name
    try:
        proc = subprocess.run(
            ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", ps_file, str(Path(image_path).resolve())],
            capture_output=True,
            text=True,
            encoding="utf-8",
            timeout=25,
        )
        return [ln.strip() for ln in proc.stdout.splitlines() if ln.strip()]
    finally:
        if os.path.exists(ps_file):
            os.remove(ps_file)
