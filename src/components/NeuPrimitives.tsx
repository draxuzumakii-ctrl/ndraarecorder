import React from 'react';

interface SurfaceProps {
  children: React.ReactNode;
  className?: string;
}

export const SoftSurface: React.FC<SurfaceProps> = ({ children, className = '' }) => (
  <div className={`neu-raised rounded-2xl p-5 sm:p-6 ${className}`}>{children}</div>
);

export const SoftInset: React.FC<SurfaceProps> = ({ children, className = '' }) => (
  <div className={`neu-inset rounded-xl p-3.5 ${className}`}>{children}</div>
);

interface ToggleProps {
  checked: boolean;
  onChange: (checked: boolean) => void;
  disabled?: boolean;
  label: string;
  description?: string;
}

export const SoftToggle: React.FC<ToggleProps> = ({
  checked,
  onChange,
  disabled = false,
  label,
  description,
}) => (
  <button
    type="button"
    role="switch"
    aria-checked={checked}
    disabled={disabled}
    onClick={() => onChange(!checked)}
    className={`group flex w-full min-h-[44px] items-center justify-between gap-4 rounded-xl px-3 py-2 text-left transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FF4D4D] ${
      disabled ? 'cursor-not-allowed opacity-50' : 'cursor-pointer hover:bg-white/[0.02]'
    }`}
  >
    <div className="min-w-0 flex-1">
      <div className="text-sm font-medium text-[#F1F3F5]">{label}</div>
      {description ? (
        <div className="mt-0.5 text-xs text-[#9AA1AA]">{description}</div>
      ) : null}
    </div>
    <span
      aria-hidden="true"
      className={`relative inline-flex h-7 w-12 shrink-0 items-center rounded-full p-1 transition-colors duration-150 neu-inset ${
        checked ? 'bg-[#E53935]/25' : ''
      }`}
    >
      <span
        className={`inline-block h-5 w-5 rounded-full transition-transform duration-150 ${
          checked
            ? 'translate-x-5 bg-gradient-to-br from-[#FF4D4D] to-[#D32F2F] shadow-[0_2px_8px_rgba(229,57,53,0.6)]'
            : 'translate-x-0 bg-[#6C747E] shadow-[0_2px_4px_rgba(0,0,0,0.45)]'
        }`}
      />
    </span>
  </button>
);

export interface SegmentedOption<T extends string | number> {
  value: T;
  label: string;
  disabled?: boolean;
}

interface SegmentedControlProps<T extends string | number> {
  options: SegmentedOption<T>[];
  value: T;
  onChange: (value: T) => void;
  disabled?: boolean;
  ariaLabel: string;
}

export function SegmentedControl<T extends string | number>({
  options,
  value,
  onChange,
  disabled = false,
  ariaLabel,
}: SegmentedControlProps<T>) {
  return (
    <div
      role="radiogroup"
      aria-label={ariaLabel}
      className="neu-inset grid auto-cols-fr grid-flow-col gap-1.5 rounded-xl p-1.5"
    >
      {options.map((opt) => {
        const active = opt.value === value;
        const isDisabled = disabled || opt.disabled;
        return (
          <button
            key={String(opt.value)}
            type="button"
            role="radio"
            aria-checked={active}
            disabled={isDisabled}
            onClick={() => onChange(opt.value)}
            className={`min-h-[40px] rounded-lg px-2.5 py-2 text-xs font-medium whitespace-nowrap shrink-0 transition-all duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FF4D4D] ${
              active
                ? 'bg-gradient-to-br from-[#343A42] to-[#292E34] text-[#F1F3F5] shadow-[3px_3px_8px_rgba(14,16,19,0.75),-2px_-2px_6px_rgba(58,64,72,0.22)] ring-1 ring-[#E53935]/55'
                : 'text-[#9AA1AA] hover:text-[#F1F3F5]'
            } ${isDisabled ? 'cursor-not-allowed opacity-40' : 'cursor-pointer'}`}
          >
            {opt.label}
          </button>
        );
      })}
    </div>
  );
}

interface DbMeterBarProps {
  label: string;
  dbValue: number; // -60 to 0
  active: boolean;
  highlightPeak?: boolean;
}

export const DbMeterBar: React.FC<DbMeterBarProps> = ({
  label,
  dbValue,
  active,
  highlightPeak = false,
}) => {
  const normalized = Math.max(0, Math.min(100, ((dbValue + 60) / 60) * 100));
  const isHot = dbValue > -6;
  const isClipZone = dbValue > -2;

  return (
    <div className="space-y-1.5">
      <div className="flex items-center justify-between text-xs">
        <span className="font-medium text-[#CBD2D9]">{label}</span>
        <span className="font-mono-tabular text-[#9AA1AA]">
          {active ? `${dbValue.toFixed(1)} dBFS` : 'Inactive'}
        </span>
      </div>
      <div className="neu-inset relative h-2.5 w-full overflow-hidden rounded-full">
        <div
          className={`h-full rounded-full transition-all duration-75 ${
            !active
              ? 'bg-[#3D434C]/40'
              : isClipZone || highlightPeak
                ? 'bg-gradient-to-r from-[#10B981] via-[#F59E0B] to-[#FF4D4D]'
                : isHot
                  ? 'bg-gradient-to-r from-[#10B981] to-[#F59E0B]'
                  : 'bg-[#10B981]'
          }`}
          style={{ width: `${active ? normalized : 0}%` }}
        />
      </div>
    </div>
  );
};
