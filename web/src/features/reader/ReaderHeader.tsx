import { forwardRef } from 'react';
import { Icon, IconButton } from '../../ui';
import s from './reader.module.css';

interface Props {
  label: string;
  onPicker: () => void;
  onDisplay: () => void;
  onListen: () => void;
  /** Opens the Commentary / Compare translations sheet (optional: hidden when absent). */
  onLibrary?: () => void;
  /** Opens the reader menu (chapter notes, notes in this book). */
  onMore?: () => void;
  prevTo?: string;
  nextTo?: string;
}

/** Compact sticky header: previous / reference (opens the picker) / next, plus listen and display options. */
export const ReaderHeader = forwardRef<HTMLElement, Props>(function ReaderHeader({ label, onPicker, onDisplay, onListen, onLibrary, onMore, prevTo, nextTo }, ref) {
  return (
    <header className={`${s.bar} glass`} ref={ref}>
      <h1 className="sr-only">{label}</h1>
      <IconButton icon="chevron-left" label="Previous chapter" size="sm" to={prevTo} disabled={!prevTo} />
      <button type="button" className={s.refButton} onClick={onPicker} aria-haspopup="dialog" aria-label={`${label}, choose book and chapter`}>
        <span className={s.refLabel} data-testid="reader-reference">
          {label}
        </span>
        <Icon name="chevron-down" size={18} />
      </button>
      <IconButton icon="chevron-right" label="Next chapter" size="sm" to={nextTo} disabled={!nextTo} />
      <span className={s.barSpacer} />
      {onLibrary && <IconButton icon="read" label="Commentary and translations" size="sm" onClick={onLibrary} />}
      <IconButton icon="listen" label="Listen to this chapter" size="sm" onClick={onListen} />
      <IconButton icon="type" label="Reading options" size="sm" onClick={onDisplay} />
      {onMore && <IconButton icon="more" label="More" size="sm" onClick={onMore} />}
    </header>
  );
});
