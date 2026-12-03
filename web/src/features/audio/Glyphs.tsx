import type { SVGProps } from 'react';

/** Local icons the shared set lacks (wanted in `ui/Icon`: `flag`, `replay-15`, `forward-15`). */
const base: SVGProps<SVGSVGElement> = { width: 24, height: 24, viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', strokeWidth: 1.8, strokeLinecap: 'round', strokeLinejoin: 'round', 'aria-hidden': true };

export function FlagGlyph({ filled, size = 22 }: { filled?: boolean; size?: number }) {
  return (
    <svg {...base} width={size} height={size} fill={filled ? 'currentColor' : 'none'}>
      <path d="M5 21V4 M5 4h11l-2 4 2 4H5" />
    </svg>
  );
}

export function SkipGlyph({ back, size = 28 }: { back?: boolean; size?: number }) {
  return (
    <svg {...base} width={size} height={size}>
      {back ? <path d="M3.5 12a8.5 8.5 0 1 1 2.6 6.1 M3.5 5v7h7" /> : <path d="M20.5 12a8.5 8.5 0 1 0-2.6 6.1 M20.5 5v7h-7" />}
      <text x="12" y="15.4" textAnchor="middle" fontSize="7.6" fontWeight="700" fill="currentColor" stroke="none" fontFamily="var(--font-ui)">
        15
      </text>
    </svg>
  );
}
