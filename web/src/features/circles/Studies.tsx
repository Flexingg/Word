import { useMemo, useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { followBookTarget, followLive, followTarget, overlaps, rangeLabel, scheduleItemFromText, type Study, type StudyItem } from '../../lib/circles/extras';
import { localDay, timeAgo } from '../../lib/circles/model';
import { decodeVerseId, readPath } from '../../lib/bible';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, IconButton, PageHeader, Sheet, Spinner } from '../../ui';
import { whoOf, type Who } from './api';
import * as api2 from './api2';
import { startFollowing, startLeading } from './follow';
import { useActivity, useMembers, useMyCircles } from './hooks';
import { useAnswers, useCircleBooks, useQuestions, useStudies, useStudyNotes, type Question } from './hooks2';
import { Passage } from './Passage';
import { NoteRow } from './SharedNotes';
import { useNames } from './ui';
import { VerseActivityCard } from './VerseActivityCard';
import s from './circles.module.css';

const fail = (what: string) => (e: unknown) => toast(`${what}: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });

function StudyForm({ cid, me, study, onClose }: { cid: string; me: Who; study?: Study; onClose: (id?: string) => void }) {
  const circleBooks = useCircleBooks(cid);
  const [title, setTitle] = useState(study?.title ?? '');
  const [description, setDescription] = useState(study?.description ?? '');
  const [schedule, setSchedule] = useState<StudyItem[]>(study?.schedule ?? []);
  const [bookId, setBookId] = useState(study?.bookId ?? '');
  const [passage, setPassage] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState('');
  const add = () => {
    const item = scheduleItemFromText(passage, schedule.length + 1);
    if (!item) return setErr(`I could not read "${passage}" as a passage. Try "Romans 1" or "John 3:16-21".`);
    setErr('');
    setSchedule([...schedule, item]);
    setPassage('');
  };
  const save = async () => {
    if (!title.trim() || busy) return;
    setBusy(true);
    const chosenBook = circleBooks.data.find((b) => b.id === bookId);
    const bookFields = bookId
      ? { bookId, bookTitle: chosenBook?.title ?? study?.bookTitle ?? '' }
      : { bookId: null, bookTitle: null };
    try {
      if (study) {
        await api2.updateStudy(cid, study.id, { title, description, schedule, current: study.current, ...bookFields });
        onClose(study.id);
      } else onClose(await api2.createStudy(cid, me, { title, description, schedule, ...(bookId ? bookFields : {}) }));
    } catch (e) {
      fail('Could not save the study')(e);
    } finally {
      setBusy(false);
    }
  };
  return (
    <Sheet open onClose={() => onClose()} title={study ? 'Edit study' : 'New study'} size="full">
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          void save();
        }}
      >
        <label className={s.field}>
          Title
          <input value={title} maxLength={120} onChange={(e) => setTitle(e.target.value)} placeholder="Romans, week by week" autoFocus />
        </label>
        <label className={s.field}>
          Description (optional)
          <textarea value={description} maxLength={2000} onChange={(e) => setDescription(e.target.value)} />
        </label>
        {circleBooks.data.length > 0 && (
          <label className={s.field}>
            Companion book (optional)
            <select value={bookId} onChange={(e) => setBookId(e.target.value)}>
              <option value="">None</option>
              {circleBooks.data.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.title}
                </option>
              ))}
            </select>
          </label>
        )}
        <h3 className={s.sectionTitle}>Schedule</h3>
        <ol className={s.list}>
          {schedule.map((it, i) => (
            <li key={i} className={s.row}>
              <span className={s.grow}>
                Week {i + 1}: {it.label}
              </span>
              <IconButton
                icon="trash"
                label={`Remove ${it.label}`}
                size="sm"
                onClick={() => setSchedule(schedule.filter((_, j) => j !== i).map((x, j) => ({ ...x, week: j + 1 })))}
              />
            </li>
          ))}
        </ol>
        <div className={s.inline}>
          <input className={s.input} aria-label="Add a passage" placeholder="Add a passage, e.g. Romans 1" value={passage} onChange={(e) => setPassage(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && (e.preventDefault(), add())} />
          <Button type="button" variant="tonal" onClick={add} disabled={!passage.trim()}>
            Add
          </Button>
        </div>
        {err && <p className={s.error}>{err}</p>}
        <Button type="submit" loading={busy} disabled={!title.trim()}>
          Save study
        </Button>
      </form>
    </Sheet>
  );
}

function QuestionCard({ cid, sid, q, me, owner }: { cid: string; sid: string; q: Question; me: Who; owner: boolean }) {
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState('');
  const answers = useAnswers(cid, sid, q.id, open);
  const post = () => {
    const text = draft;
    if (!text.trim()) return;
    setDraft('');
    api2.addAnswer(cid, sid, q.id, me, text).catch((e: unknown) => {
      setDraft(text);
      fail('Could not post')(e);
    });
  };
  return (
    <Card variant="surface" className={s.prayer} data-testid="study-question">
      <p className={s.prayerText}>{q.text}</p>
      <div className={s.actions}>
        <span className={s.small}>{q.authorName || 'Former member'}</span>
        <Button size="sm" variant="tonal" onClick={() => setOpen((o) => !o)} aria-expanded={open}>
          {open ? 'Hide answers' : 'Answers'}
        </Button>
        {(q.author === me.uid || owner) && (
          <IconButton
            icon="trash"
            label="Delete question"
            size="sm"
            onClick={() => window.confirm('Delete this question and its answers?') && void api2.deleteQuestion(cid, sid, q.id).catch(fail('Could not delete'))}
          />
        )}
      </div>
      {open && (
        <div className={s.thread}>
          {answers.loading ? (
            <Spinner />
          ) : answers.data.length === 0 ? (
            <span className={s.muted}>No answers yet.</span>
          ) : (
            answers.data.map((a) => (
              <div key={a.id} className={s.update}>
                <p className={s.updateText}>{a.text}</p>
                <span className={s.small}>
                  {a.authorName || 'Former member'} · {timeAgo(a.createdMs)}
                  {a.author === me.uid && (
                    <>
                      {' · '}
                      <button type="button" className={s.small} style={{ background: 'none', border: 0, padding: 0, color: 'var(--primary)', cursor: 'pointer' }} onClick={() => void api2.deleteAnswer(cid, sid, q.id, a.id).catch(fail('Could not delete'))}>
                        Delete
                      </button>
                    </>
                  )}
                </span>
              </div>
            ))
          )}
          <form
            className={s.inline}
            onSubmit={(e) => {
              e.preventDefault();
              post();
            }}
          >
            <input className={s.input} aria-label="Your answer" placeholder="Your answer" value={draft} maxLength={4000} onChange={(e) => setDraft(e.target.value)} />
            <Button type="submit" size="sm" disabled={!draft.trim()}>
              Post
            </Button>
          </form>
        </div>
      )}
    </Card>
  );
}

/** /circles/:cid/studies/:sid */
export function StudyPage() {
  const { cid = '', sid = '' } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const studies = useStudies(cid);
  const circles = useMyCircles();
  const members = useMembers(cid);
  const names = useNames(members.data);
  const questions = useQuestions(cid, sid);
  const notes = useStudyNotes(cid, sid);
  const activity = useActivity(cid);
  const [editing, setEditing] = useState(false);
  const [question, setQuestion] = useState('');
  const study = studies.data.find((x) => x.id === sid);
  const item = study?.schedule[study.current];
  const verseCards = useMemo(() => (item ? activity.data.filter((a) => a.verse && overlaps(a.verse, item)) : []), [activity.data, item]);

  if (studies.loading) return <Spinner />;
  if (!study || !user) return <EmptyState icon="notes" title="Study not found" action={<Button to={`/circles/${cid}/studies`}>Back to studies</Button>} />;
  const me = whoOf(user);
  const day = localDay();
  const here = questions.data.filter((q) => q.index === study.current);
  const passageNotes = notes.data.filter((n) => n.kind !== 'meeting' && (!item || !n.passage || overlaps(n.passage, item)));
  const meetings = notes.data.filter((n) => n.kind === 'meeting');
  const first = item ? decodeVerseId(item.start) : null;

  const newNote = async () => {
    try {
      const id = await api2.createNote(cid, me, { title: `Notes: ${item?.label ?? study.title}`, kind: 'note', studyId: sid, ...(item ? { passage: { start: item.start, end: item.end } } : {}) });
      navigate(`/circles/${cid}/notes/${id}`);
    } catch (e) {
      fail('Could not create the note')(e);
    }
  };
  const meeting = async () => {
    const id = api2.meetingId(sid, day);
    try {
      await api2.ensureNote(cid, id, me, { title: `Meeting ${day}: ${item?.label ?? study.title}`, kind: 'meeting', studyId: sid, day, ...(item ? { passage: { start: item.start, end: item.end } } : {}) });
      navigate(`/circles/${cid}/notes/${id}`);
    } catch (e) {
      fail('Could not create the meeting note')(e);
    }
  };
  const ask = () => {
    const text = question;
    if (!text.trim()) return;
    setQuestion('');
    api2.addQuestion(cid, sid, me, text, study.current).catch((e: unknown) => {
      setQuestion(text);
      fail('Could not add the question')(e);
    });
  };
  const leaderLive = followLive(study.follow) && study.follow.uid !== me.uid;

  return (
    <div className={s.page}>
      <PageHeader
        title={study.title}
        subtitle={study.description || 'Bible study'}
        actions={
          <>
            <IconButton icon="arrow-left" label="All studies" to={`/circles/${cid}/studies`} />
            <IconButton icon="edit" label="Edit study" onClick={() => setEditing(true)} />
          </>
        }
      />

      {study.schedule.length > 0 && (
        <section className={s.section} aria-label="Schedule">
          <h2 className={s.sectionTitle}>This week</h2>
          <div className={s.weekChips} role="group" aria-label="Current week">
            {study.schedule.map((it, i) => (
              <Button key={i} size="sm" variant={i === study.current ? 'filled' : 'tonal'} aria-pressed={i === study.current} onClick={() => void api2.setCurrentWeek(cid, sid, i).catch(fail('Could not set the week'))}>
                {it.week ?? i + 1}. {it.label}
              </Button>
            ))}
          </div>
        </section>
      )}

      {study.bookId && (
        <div className={s.actions}>
          <Button size="sm" variant="tonal" icon="read" to={`/books/${study.bookId}/0`}>
            Open {study.bookTitle || 'book'}
          </Button>
        </div>
      )}

      {item && (
        <Card variant="tonal" padding="lg">
          <Passage range={item} />
          <div className={s.actions} style={{ marginTop: 10 }}>
            {first && (
              <Button
                size="sm"
                icon="read"
                variant="tonal"
                onClick={() => {
                  startLeading({ cid, sid });
                  void api2.announceLeading(cid, sid, me, study.title).catch(() => undefined);
                  navigate(readPath(first));
                }}
              >
                Lead in the reader
              </Button>
            )}
            {leaderLive && (
              <Button
                size="sm"
                icon="eye"
                onClick={() => {
                  startFollowing({ cid, sid });
                  const bookT = followBookTarget(study.follow!);
                  if (bookT) {
                    navigate(`/books/${bookT.bookId}/${bookT.section}${bookT.block > 0 ? `?block=${bookT.block}` : ''}`);
                    return;
                  }
                  const bibleT = followTarget(study.follow!);
                  if (bibleT) navigate(readPath(bibleT));
                }}
              >
                Follow {study.follow!.name || 'the leader'}
              </Button>
            )}
          </div>
        </Card>
      )}

      {verseCards.length > 0 && (
        <section className={s.section} aria-label="Shared verses">
          <h2 className={s.sectionTitle}>Shared verses</h2>
          {verseCards.map((a) => (
            <VerseActivityCard key={a.id} a={a} />
          ))}
        </section>
      )}

      <section className={s.section} aria-label="Discussion questions">
        <h2 className={s.sectionTitle}>Discussion questions</h2>
        {questions.loading ? (
          <Spinner />
        ) : here.length === 0 ? (
          <p className={s.muted}>No questions for this passage yet.</p>
        ) : (
          here.map((q) => <QuestionCard key={q.id} cid={cid} sid={sid} q={q} me={me} owner={circles.data.find((c) => c.id === cid)?.owners.includes(me.uid) ?? false} />)
        )}
        <form
          className={s.inline}
          onSubmit={(e) => {
            e.preventDefault();
            ask();
          }}
        >
          <input className={s.input} aria-label="Add a question" placeholder="Add a question" value={question} maxLength={1000} onChange={(e) => setQuestion(e.target.value)} />
          <Button type="submit" size="sm" disabled={!question.trim()}>
            Add
          </Button>
        </form>
      </section>

      <section className={s.section} aria-label="Notes for this passage">
        <div className={s.sectionHead}>
          <h2 className={s.sectionTitle}>Shared notes</h2>
          <div className={s.actions}>
            <Button size="sm" variant="tonal" icon="plus" onClick={newNote}>
              Note
            </Button>
            <Button size="sm" variant="tonal" icon="notes" onClick={meeting}>
              Meeting notes
            </Button>
          </div>
        </div>
        {passageNotes.length + meetings.length === 0 ? (
          <p className={s.muted}>None yet.</p>
        ) : (
          <ul className={s.list}>
            {[...meetings, ...passageNotes].map((n) => (
              <NoteRow key={n.id} cid={cid} n={n} names={names} />
            ))}
          </ul>
        )}
      </section>

      {editing && <StudyForm cid={cid} me={me} study={study} onClose={() => setEditing(false)} />}
    </div>
  );
}

/** /circles/:cid/studies */
export function StudiesPage() {
  const { cid = '' } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const studies = useStudies(cid);
  const [adding, setAdding] = useState(false);
  if (!user) return null;
  return (
    <div className={s.page}>
      <PageHeader title="Studies" subtitle="Read a passage a week together" actions={<IconButton icon="arrow-left" label="Back to circle" to={`/circles/${cid}`} />} />
      <div className={s.actions}>
        <Button icon="plus" size="sm" onClick={() => setAdding(true)}>
          New study
        </Button>
      </div>
      {studies.loading ? (
        <Spinner />
      ) : studies.data.length === 0 ? (
        <EmptyState icon="plans" title="No studies yet" description="Create one with a passage for each week." />
      ) : (
        <ul className={s.list}>
          {studies.data.map((st) => (
            <li key={st.id}>
              <Card to={`/circles/${cid}/studies/${st.id}`} data-testid="study">
                <span className={s.title}>{st.title}</span>
                <span className={s.muted} style={{ display: 'block' }}>
                  {st.schedule.length > 0 ? `Week ${st.current + 1}: ${rangeLabel(st.schedule[st.current]!)}` : 'No passages yet'}
                </span>
              </Card>
            </li>
          ))}
        </ul>
      )}
      {adding && (
        <StudyForm
          cid={cid}
          me={whoOf(user)}
          onClose={(id) => {
            setAdding(false);
            if (id) navigate(`/circles/${cid}/studies/${id}`);
          }}
        />
      )}
    </div>
  );
}
