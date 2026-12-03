import { useState, type FormEvent } from 'react';
import { Button } from '../../ui';
import { formatTags, parseTags, validateNoteInput, type Note, type NoteInput } from '../../data/noteModel';
import s from './notes.module.css';

interface Props {
  initial?: Note;
  onSubmit: (input: NoteInput) => void;
  onCancel?: () => void;
}

export function NoteForm({ initial, onSubmit, onCancel }: Props) {
  const [title, setTitle] = useState(initial?.title ?? '');
  const [bodyMd, setBodyMd] = useState(initial?.bodyMd ?? '');
  const [tags, setTags] = useState(formatTags(initial?.tags ?? []));
  const [errors, setErrors] = useState<string[]>([]);

  function submit(e: FormEvent) {
    e.preventDefault();
    const input: NoteInput = { title, bodyMd, tags: parseTags(tags) };
    const problems = validateNoteInput(input);
    setErrors(problems);
    if (problems.length) return;
    onSubmit(input);
    if (!initial) {
      setTitle('');
      setBodyMd('');
      setTags('');
    }
  }

  return (
    <form className={s.form} onSubmit={submit}>
      <label className={s.field}>
        <span>Title</span>
        <input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={500} placeholder="Title" />
      </label>
      <label className={s.field}>
        <span>Note (Markdown)</span>
        <textarea value={bodyMd} onChange={(e) => setBodyMd(e.target.value)} rows={initial ? 8 : 4} placeholder="Write in Markdown…" />
      </label>
      <label className={s.field}>
        <span>Tags (comma separated)</span>
        <input value={tags} onChange={(e) => setTags(e.target.value)} placeholder="prayer, psalms" />
      </label>
      {errors.map((m) => (
        <p key={m} className={s.error} role="alert">
          {m}
        </p>
      ))}
      <div className={s.row}>
        <Button type="submit">{initial ? 'Save' : 'Add note'}</Button>
        {onCancel && (
          <Button variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
        )}
      </div>
    </form>
  );
}
