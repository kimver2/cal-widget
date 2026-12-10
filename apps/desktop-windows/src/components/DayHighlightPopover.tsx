import React from 'react';
import { IconX } from './Icons.tsx';

interface DayHighlightPopoverProps {
  dateKey: string;
  currentColor: string | null;
  position: { top: number; left: number };
  onSelectColor: (color: string) => void;
  onClearColor: () => void;
  onClose: () => void;
}

const HIGHLIGHT_SWATCHES = [
  'rgba(79, 142, 247, 0.28)',
  'rgba(16, 185, 129, 0.28)',
  'rgba(245, 158, 11, 0.28)',
  'rgba(239, 68, 68, 0.28)',
  'rgba(139, 92, 246, 0.28)',
  'rgba(236, 72, 153, 0.28)',
  'rgba(20, 184, 166, 0.28)',
  'rgba(148, 163, 184, 0.28)',
];

function toRgbaTint(hex: string): string {
  const clean = hex.replace('#', '');
  if (clean.length !== 6) return hex;
  const r = Number.parseInt(clean.slice(0, 2), 16);
  const g = Number.parseInt(clean.slice(2, 4), 16);
  const b = Number.parseInt(clean.slice(4, 6), 16);
  return `rgba(${r}, ${g}, ${b}, 0.28)`;
}

export function DayHighlightPopover({
  dateKey,
  currentColor,
  position,
  onSelectColor,
  onClearColor,
  onClose,
}: DayHighlightPopoverProps) {
  return (
    <>
      <div className="popover-clickaway-backdrop" onClick={onClose} />
      <div
        className="highlight-popover"
        style={{ top: `${position.top}px`, left: `${position.left}px` }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="highlight-header">
          <span>{dateKey} 배경색</span>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="닫기">
            <IconX size={14} />
          </button>
        </div>
        <div className="highlight-swatches">
          {HIGHLIGHT_SWATCHES.map((swatch) => (
            <button
              key={swatch}
              type="button"
              className={`color-swatch ${currentColor === swatch ? 'selected' : ''}`}
              style={{ backgroundColor: swatch }}
              onClick={() => onSelectColor(swatch)}
              aria-label={`배경색 ${swatch}`}
            />
          ))}
        </div>
        <div className="highlight-actions">
          <label className="custom-color-label">
            직접 선택
            <input
              type="color"
              defaultValue="#4F8EF7"
              onChange={(e) => onSelectColor(toRgbaTint(e.target.value))}
            />
          </label>
          <button type="button" onClick={onClearColor}>
            배경 지우기
          </button>
        </div>
      </div>
    </>
  );
}
