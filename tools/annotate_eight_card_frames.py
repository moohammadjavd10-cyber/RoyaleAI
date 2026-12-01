#!/usr/bin/env python3
"""Offline bounding-box annotator for RoyaleAI's ten ally/enemy troop classes.

Usage:
  python tools/annotate_eight_card_frames.py --images path/to/frames --labels path/to/labels
Keys: 0-9 select class, n/p next/previous image, s save, u undo, d delete selected,
      left-click drag to add a box, right-click a box to select it, q quit.
"""
from __future__ import annotations

import argparse
from pathlib import Path
import cv2

CLASSES = [
    "ally_giant", "enemy_giant",
    "ally_prince", "enemy_prince",
    "ally_bomber", "enemy_bomber",
    "ally_mega_minion", "enemy_mega_minion",
    "ally_lumberjack", "enemy_lumberjack",
]
EXTS = {".jpg", ".jpeg", ".png", ".webp"}


class Annotator:
    def __init__(self, images: list[Path], labels: Path):
        self.images, self.labels = images, labels
        self.index = 0
        self.class_id = 0
        self.boxes: list[list[float | int]] = []
        self.undo_stack: list[list[list[float | int]]] = []
        self.drag_start: tuple[int, int] | None = None
        self.cursor: tuple[int, int] | None = None
        self.selected: int | None = None
        self.dirty = False
        self.image = None
        self.load()

    def label_path(self) -> Path:
        return self.labels / f"{self.images[self.index].stem}.txt"

    def load(self):
        self.image = cv2.imread(str(self.images[self.index]))
        if self.image is None:
            raise RuntimeError(f"Cannot read image: {self.images[self.index]}")
        self.boxes = []
        path = self.label_path()
        if path.exists():
            for line_no, line in enumerate(path.read_text().splitlines(), 1):
                parts = line.split()
                if len(parts) != 5:
                    raise ValueError(f"{path}:{line_no}: expected class cx cy w h")
                cls, cx, cy, w, h = int(parts[0]), *map(float, parts[1:])
                if not 0 <= cls < len(CLASSES) or not all(0 <= v <= 1 for v in (cx, cy, w, h)):
                    raise ValueError(f"{path}:{line_no}: invalid YOLO label")
                self.boxes.append([cls, cx, cy, w, h])
        self.dirty = False
        self.selected = None
        self.undo_stack.clear()

    def save(self):
        self.labels.mkdir(parents=True, exist_ok=True)
        lines = ["%d %.6f %.6f %.6f %.6f" % tuple(box) for box in self.boxes]
        self.label_path().write_text("\n".join(lines) + ("\n" if lines else ""), encoding="utf-8")
        self.dirty = False
        print(f"Saved {self.label_path()} ({len(lines)} boxes)")

    def snapshot(self):
        self.undo_stack.append([box.copy() for box in self.boxes])
        if len(self.undo_stack) > 30:
            self.undo_stack.pop(0)

    def point_box(self, x: int, y: int) -> int | None:
        h, w = self.image.shape[:2]
        for i in range(len(self.boxes) - 1, -1, -1):
            _, cx, cy, bw, bh = self.boxes[i]
            x1, x2 = (cx - bw / 2) * w, (cx + bw / 2) * w
            y1, y2 = (cy - bh / 2) * h, (cy + bh / 2) * h
            if x1 <= x <= x2 and y1 <= y <= y2:
                return i
        return None

    def mouse(self, event, x, y, flags, _):
        if event == cv2.EVENT_LBUTTONDOWN:
            self.drag_start = (x, y)
            self.cursor = (x, y)
        elif event == cv2.EVENT_MOUSEMOVE and self.drag_start:
            self.cursor = (x, y)
        elif event == cv2.EVENT_LBUTTONUP and self.drag_start:
            x0, y0 = self.drag_start
            self.drag_start = None
            h, w = self.image.shape[:2]
            x1, x2 = sorted((max(0, min(w, x0)), max(0, min(w, x))))
            y1, y2 = sorted((max(0, min(h, y0)), max(0, min(h, y))))
            if x2 - x1 >= 3 and y2 - y1 >= 3:
                self.snapshot()
                self.boxes.append([self.class_id, (x1+x2)/(2*w), (y1+y2)/(2*h),
                                   (x2-x1)/w, (y2-y1)/h])
                self.dirty = True
            self.cursor = None
        elif event == cv2.EVENT_RBUTTONDOWN:
            self.selected = self.point_box(x, y)

    def render(self):
        frame = self.image.copy()
        h, w = frame.shape[:2]
        for i, (cls, cx, cy, bw, bh) in enumerate(self.boxes):
            x1, x2 = int((cx-bw/2)*w), int((cx+bw/2)*w)
            y1, y2 = int((cy-bh/2)*h), int((cy+bh/2)*h)
            color = (0, 220, 0) if i != self.selected else (0, 165, 255)
            cv2.rectangle(frame, (x1,y1), (x2,y2), color, 2)
            cv2.putText(frame, f"{int(cls)}:{CLASSES[int(cls)]}", (x1,max(18,y1-5)),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.48, color, 1, cv2.LINE_AA)
        if self.drag_start and self.cursor:
            cv2.rectangle(frame, self.drag_start, self.cursor, (255, 255, 0), 1)
        status = f"{self.index+1}/{len(self.images)}  class[{self.class_id}]={CLASSES[self.class_id]}  boxes={len(self.boxes)}"
        if self.dirty:
            status += "  UNSAVED"
        cv2.rectangle(frame, (0,0), (w,30), (25,25,25), -1)
        cv2.putText(frame, status, (8,21), cv2.FONT_HERSHEY_SIMPLEX, .55, (255,255,255), 1)
        return frame

    def run(self):
        name = "RoyaleAI - 8 card troop annotator"
        cv2.namedWindow(name, cv2.WINDOW_NORMAL)
        cv2.setMouseCallback(name, self.mouse)
        while True:
            cv2.imshow(name, self.render())
            key = cv2.waitKey(20) & 0xFF
            if key == ord('q') or key == 27:
                break
            elif ord('0') <= key <= ord('9'):
                self.class_id = key - ord('0')
            elif key == ord('s'):
                self.save()
            elif key == ord('u') and self.undo_stack:
                self.boxes = self.undo_stack.pop()
                self.dirty = True
                self.selected = None
            elif key == ord('d') and self.selected is not None:
                self.snapshot()
                self.boxes.pop(self.selected)
                self.selected = None
                self.dirty = True
            elif key in (ord('n'), ord('p')):
                if self.dirty:
                    print("Unsaved edits: press s to save before changing image.")
                    continue
                nxt = self.index + (1 if key == ord('n') else -1)
                if 0 <= nxt < len(self.images):
                    self.index = nxt
                    self.load()
        cv2.destroyAllWindows()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--images", type=Path, required=True)
    parser.add_argument("--labels", type=Path, required=True)
    args = parser.parse_args()
    images = sorted(p for p in args.images.iterdir() if p.suffix.lower() in EXTS)
    if not images:
        parser.error(f"No images found in {args.images}")
    Annotator(images, args.labels).run()


if __name__ == "__main__":
    main()
