'use client';

import { useEffect, useId, useRef, useState } from 'react';
import { HexColorPicker } from 'react-colorful';
import { useI18n } from '@/lib/useI18n';
import { colorForDisplay } from '@/lib/colors';

export const COLOR_PRESETS = [
  '#2E6F40', '#1D4ED8', '#7C3AED', '#DB2777',
  '#DC2626', '#EA580C', '#CA8A04', '#0891B2',
];

const HEX_COLOR = /^#(?:[\da-f]{6}|[\da-f]{8})$/i;

function normalizedColor(value: string): string {
  const color = colorForDisplay(value, COLOR_PRESETS[0]).toUpperCase();
  return color.length === 7 ? `${color}FF` : color;
}

function alphaByte(percent: number): string {
  return Math.round((percent / 100) * 255).toString(16).padStart(2, '0').toUpperCase();
}

interface ColorPickerProps {
  value: string;
  onChange: (value: string) => void;
  label?: string;
  disabled?: boolean;
}

export function ColorPicker({ value, onChange, label, disabled = false }: ColorPickerProps) {
  const { tr } = useI18n();
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState(() => normalizedColor(value));
  const [hexInput, setHexInput] = useState(() => normalizedColor(value));
  const [hexValid, setHexValid] = useState(true);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const dialogRef = useRef<HTMLDivElement>(null);
  const id = useId();

  function openPicker() {
    const color = normalizedColor(value);
    setDraft(color);
    setHexInput(color);
    setHexValid(true);
    setOpen(true);
  }

  function closePicker() {
    setOpen(false);
  }

  useEffect(() => {
    if (!open) return;
    const previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    closeRef.current?.focus();
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        event.preventDefault();
        closePicker();
        return;
      }
      if (event.key !== 'Tab' || !dialogRef.current) return;
      const focusable = Array.from(dialogRef.current.querySelectorAll<HTMLElement>(
        'button:not(:disabled), input:not(:disabled), [tabindex]:not([tabindex="-1"])',
      ));
      if (!focusable.length) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    }
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
      previousFocus?.focus();
    };
  }, [open]);

  function updateDraft(color: string) {
    const normalized = normalizedColor(color);
    setDraft(normalized);
    setHexInput(normalized);
    setHexValid(true);
  }

  function changeHex(raw: string) {
    const input = raw.trim().toUpperCase();
    setHexInput(input);
    if (!HEX_COLOR.test(input)) {
      setHexValid(false);
      return;
    }
    updateDraft(input.length === 7 ? `${input}FF` : input);
    setHexInput(input);
  }

  function changeOpacity(percent: number) {
    const color = `${draft.slice(0, 7)}${alphaByte(percent)}`;
    setDraft(color);
    setHexInput(color);
    setHexValid(true);
  }

  const opacity = Math.round((parseInt(draft.slice(7, 9), 16) / 255) * 100);
  const checkerboardStyle = {
    backgroundImage: 'repeating-conic-gradient(#d1d5db 0% 25%, #ffffff 0% 50%)',
    backgroundPosition: '0 0',
    backgroundSize: '16px 16px',
  };

  return (
    <div className="space-y-1.5">
      {label && <div className="text-xs font-medium text-gray-600">{label}</div>}
      <button
        ref={triggerRef}
        type="button"
        disabled={disabled}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={openPicker}
        className="inline-flex min-h-10 items-center gap-2 rounded-md border border-gray-300 bg-white px-3 py-2 text-sm text-gray-800 hover:bg-gray-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-green-700 disabled:cursor-not-allowed disabled:opacity-50"
      >
        <span className="relative size-5 overflow-hidden rounded border border-gray-400" style={checkerboardStyle} aria-hidden="true">
          <span className="absolute inset-0" style={{ backgroundColor: colorForDisplay(value) }} />
        </span>
        <span>{tr('colorPicker.open')}</span>
        <span className="font-mono text-xs text-gray-500">{value}</span>
      </button>

      {open && (
        <div
          className="fixed inset-0 z-[100] flex items-center justify-center bg-black/50 p-4"
          onMouseDown={(event) => { if (event.target === event.currentTarget) closePicker(); }}
          onTouchStart={(event) => { if (event.target === event.currentTarget) closePicker(); }}
        >
          <section
            ref={dialogRef}
            role="dialog"
            aria-modal="true"
            aria-labelledby={`${id}-title`}
            className="max-h-[calc(100dvh-2rem)] w-full max-w-sm overflow-y-auto rounded-lg border border-gray-200 bg-white p-4 shadow-xl sm:p-5"
          >
            <header className="mb-4 flex items-center justify-between gap-3">
              <h2 id={`${id}-title`} className="text-base font-semibold text-gray-900">{tr('colorPicker.title')}</h2>
              <button
                ref={closeRef}
                type="button"
                onClick={closePicker}
                aria-label={tr('colorPicker.close')}
                className="grid size-9 place-items-center rounded-md text-gray-700 hover:bg-gray-100 focus-visible:outline-2 focus-visible:outline-green-700"
              >
                <span aria-hidden="true">×</span>
              </button>
            </header>

            <div className="mb-4 h-10 overflow-hidden rounded border border-gray-300" style={checkerboardStyle} aria-label={tr('colorPicker.preview')}>
              <div className="h-full w-full" style={{ backgroundColor: draft }} />
            </div>

            <div className="mb-1 text-xs font-medium text-gray-700">{tr('colorPicker.area')}</div>
            <HexColorPicker
              id={`${id}-color-area`}
              aria-label={tr('colorPicker.area')}
              color={draft.slice(0, 7)}
              onChange={(rgb) => updateDraft(`${rgb}${draft.slice(7, 9)}`)}
              style={{ width: '100%', height: 'min(58vw, 220px)' }}
            />

            <div className="mt-4">
              <div className="mb-1 flex justify-between text-xs font-medium text-gray-700">
                <label htmlFor={`${id}-opacity`}>{tr('colorPicker.opacity')}</label>
                <span>{tr('colorPicker.opacityValue').replace('{value}', String(opacity))}</span>
              </div>
              <input
                id={`${id}-opacity`}
                type="range"
                min="0"
                max="100"
                value={opacity}
                onChange={(event) => changeOpacity(Number(event.target.value))}
                aria-valuetext={tr('colorPicker.opacityValue').replace('{value}', String(opacity))}
                className="h-8 w-full accent-green-700"
              />
            </div>

            <div className="mt-3">
              <div className="mb-2 text-xs font-medium text-gray-700">{tr('colorPicker.presets')}</div>
              <div className="grid grid-cols-8 gap-2">
                {COLOR_PRESETS.map((preset) => {
                  const color = `${preset}${draft.slice(7, 9)}`;
                  return (
                    <button
                      key={preset}
                      type="button"
                      onClick={() => updateDraft(color)}
                      aria-label={`${tr('colorPicker.presets')}: ${preset}`}
                      aria-pressed={draft.slice(0, 7) === preset}
                      className="aspect-square min-w-0 rounded border border-gray-400 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-green-700"
                      style={checkerboardStyle}
                    >
                      <span className="block h-full w-full rounded-[inherit]" style={{ backgroundColor: color }} aria-hidden="true" />
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="mt-3">
              <label htmlFor={`${id}-hex`} className="mb-1 block text-xs font-medium text-gray-700">{tr('colorPicker.hex')}</label>
              <input
                id={`${id}-hex`}
                type="text"
                value={hexInput}
                onChange={(event) => changeHex(event.target.value)}
                maxLength={9}
                spellCheck={false}
                aria-invalid={!hexValid}
                aria-describedby={!hexValid ? `${id}-hex-error` : undefined}
                className="w-full rounded-md border border-gray-300 px-3 py-2 font-mono text-sm text-gray-900 focus:border-green-700 focus:outline-none focus:ring-2 focus:ring-green-700/20 aria-[invalid=true]:border-red-600"
              />
              {!hexValid && <p id={`${id}-hex-error`} role="alert" className="mt-1 text-xs text-red-700">{tr('colorPicker.invalidHex')}</p>}
            </div>

            <footer className="mt-5 flex justify-end gap-2 border-t border-gray-200 pt-3">
              <button type="button" onClick={closePicker} className="min-h-10 rounded-md border border-gray-300 px-3 text-sm text-gray-800 hover:bg-gray-50">
                {tr('colorPicker.cancel')}
              </button>
              <button
                type="button"
                disabled={!hexValid}
                onClick={() => { onChange(draft); closePicker(); }}
                className="min-h-10 rounded-md bg-green-700 px-3 text-sm font-medium text-white hover:bg-green-800 disabled:cursor-not-allowed disabled:opacity-50"
              >
                {tr('colorPicker.apply')}
              </button>
            </footer>
          </section>
        </div>
      )}
    </div>
  );
}