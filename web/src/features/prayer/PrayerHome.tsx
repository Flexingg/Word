import { useMemo, useState } from 'react';
import { Link, useMatch } from 'react-router';
import { Button, Chip, EmptyState, PageHeader, Segmented, Spinner, SyncBadge, Tabs } from '../../ui';
import { toast } from '../../lib/stores';
import { ALL, dueToday, passageLabel, prayNowQueue, prayedToday, type GroupFilter, type Person, type Prayer, type PrayerIndex, type SectionBy } from '../../lib/prayer/model';
import { GroupsSheet, PersonSheet } from './Sheets';
import { usePrayerActions, usePrayerData } from './data';
import s from './prayer.module.css';

type Tab = 'praying' | 'answered' | 'people';

function ago(ms: number | undefined, now: number): string {
  if (!ms) return 'Not prayed yet';
  const days = Math.floor((new Date(now).setHours(0, 0, 0, 0) - new Date(ms).setHours(0, 0, 0, 0)) / 86_400_000);
  return days <= 0 ? 'Prayed today' : days === 1 ? 'Prayed yesterday' : `Prayed ${days} days ago`;
}

export function PrayerHome() {
  const { index, loading, fromCache, hasPendingWrites } = usePrayerData();
  const actions = usePrayerActions(index);
  const [tab, setTab] = useState<Tab>('praying');
  const [by, setBy] = useState<SectionBy>('person');
  const [filter, setFilter] = useState<GroupFilter>(ALL);
  const [query, setQuery] = useState('');
  const [sheet, setSheet] = useState<'groups' | 'new-person' | { person: Person } | null>(null);
  const now = Date.now();

  const sections = useMemo(() => (tab === 'praying' ? index.praying(by, filter, query) : tab === 'answered' ? index.answered(filter, query) : []), [index, tab, by, filter, query]);
  const people = useMemo(() => (tab === 'people' ? index.peopleIn(filter.kind === 'me' ? ALL : filter, query) : []), [index, tab, filter, query]);
  const activeCount = index.all.filter((p) => p.status !== 'answered').length;
  const answeredCount = index.all.length - activeCount;
  const queue = useMemo(() => prayNowQueue(index, now), [index, now]);

  function prayed(p: Prayer) {
    void actions.prayed(p);
    toast(`Prayed${index.forOf(p).kind === 'person' ? ` for ${index.whoName(p)}` : ''}`, { kind: 'success', duration: 2000 });
  }

  return (
    <div className={s.page}>
      <PageHeader title="Prayer" subtitle="People, requests and answered prayers" actions={!loading && <SyncBadge fromCache={fromCache} hasPendingWrites={hasPendingWrites} />} />
      <div className={s.actions}>
        <Button icon="prayer" to="/prayer/now" disabled={queue.length === 0}>
          Pray now{queue.length > 0 ? ` (${queue.length})` : ''}
        </Button>
        <Button icon="plus" variant="tonal" to={filter.kind === 'group' ? `/prayer/new?groupId=${encodeURIComponent(filter.id)}` : '/prayer/new'}>Add prayer</Button>
      </div>
      <div className={s.search}>
        <input type="search" aria-label={tab === 'people' ? 'Search people' : 'Search prayers'} placeholder={tab === 'people' ? 'Search people' : 'Search prayers'} value={query} onChange={(e) => setQuery(e.target.value)} />
      </div>
      <Tabs
        label="Prayer sections"
        value={tab}
        onChange={(t) => {
          if (t === 'people' && filter.kind === 'me') setFilter(ALL);
          setTab(t);
        }}
        tabs={[
          { value: 'praying', label: `Praying ${activeCount}` },
          { value: 'answered', label: `Answered ${answeredCount}` },
          { value: 'people', label: `People ${index.people.length}` },
        ]}
      />
      <div className={s.chips} role="group" aria-label="Filter by group">
        <Chip selected={filter.kind === 'all'} onClick={() => setFilter(ALL)}>All</Chip>
        {tab !== 'people' && <Chip selected={filter.kind === 'me'} onClick={() => setFilter({ kind: 'me' })}>Me</Chip>}
        {index.groups.map((g) => (
          <Chip key={g.id} selected={filter.kind === 'group' && filter.id === g.id} onClick={() => setFilter({ kind: 'group', id: g.id })}>{g.name}</Chip>
        ))}
        <Chip icon="settings" onClick={() => setSheet('groups')}>Groups</Chip>
      </div>
      {tab === 'praying' && (
        <Segmented label="Group prayers by" size="sm" value={by} onChange={setBy} options={[{ value: 'person', label: 'By person' }, { value: 'group', label: 'By group' }]} />
      )}

      {loading && <Spinner />}

      {tab !== 'people' &&
        !loading &&
        (sections.length === 0 ? (
          <EmptyState
            icon="prayer"
            title={tab === 'answered' ? 'No answered prayers yet' : query || filter.kind !== 'all' ? 'No matching prayers' : 'Nothing to pray for yet'}
            description={tab === 'answered' ? 'When God answers, mark the prayer answered and it will rest here.' : 'Add a request, a person, and the verses you are standing on.'}
            action={tab === 'praying' ? <Button to="/prayer/new">Add prayer</Button> : undefined}
          />
        ) : (
          sections.map((sec) => (
            <section key={sec.key} className={s.group} aria-label={sec.title}>
              <div className={s.groupHead}>
                <h2 className={s.groupTitle}>{sec.title}</h2>
                {sec.subtitle && <span className={s.muted}>{sec.subtitle}</span>}
              </div>
              <ul className={s.list}>
                {sec.prayers.map((p) => (
                  <PrayerCard key={p.id} p={p} index={index} now={now} onPrayed={() => prayed(p)} />
                ))}
              </ul>
            </section>
          ))
        ))}

      {tab === 'people' && !loading && (
        <section className={s.group} aria-label="People">
          <div className={s.actions}>
            <Button icon="plus" variant="tonal" onClick={() => setSheet('new-person')}>Add person</Button>
          </div>
          {people.length === 0 && <p className={s.muted}>{index.people.length ? 'No people match this search or group.' : 'No people yet. Add someone you pray for.'}</p>}
          <ul className={s.list}>
            {people.map((person) => {
              const [act, ans] = index.counts(person.id);
              const gn = person.groupIds.flatMap((g) => index.groupsById.get(g)?.name ?? []).join(' · ');
              return (
                <li key={person.id}>
                  <button type="button" className={s.card} data-testid="person" onClick={() => setSheet({ person })}>
                    <span className={s.inline}><strong className={s.cardMain}>{person.name}</strong><span className={s.muted}>Edit</span></span>
                    <span className={s.muted}>{[gn, `${act} praying`, ans ? `${ans} answered` : ''].filter(Boolean).join(' · ')}</span>
                    {person.note && <span className={s.excerpt}>{person.note}</span>}
                  </button>
                </li>
              );
            })}
          </ul>
        </section>
      )}

      {sheet === 'groups' && (
        <GroupsSheet
          people={index.peopleIn(ALL, '')}
          onMembers={actions.setMembers}
          groups={index.groups}
          onClose={() => setSheet(null)}
          onAdd={(n) => void actions.addGroup(n)}
          onRename={(g, n) => actions.renameGroup(g, n)}
          onDelete={(g) => {
            if (filter.kind === 'group' && filter.id === g.id) setFilter(ALL);
            void actions.deleteGroup(g.id);
          }}
        />
      )}
      {sheet === 'new-person' && (
        <PersonSheet initialGroupId={filter.kind === 'group' ? filter.id : undefined} groups={index.groups} onClose={() => setSheet(null)} onAddGroup={actions.addGroup} onSave={(n, note, g) => { actions.savePerson(undefined, n, note, g); setQuery(''); setSheet(null); }} />
      )}
      {sheet && typeof sheet === 'object' && (
        <PersonSheet
          person={sheet.person}
          groups={index.groups}
          onClose={() => setSheet(null)}
          onAddGroup={actions.addGroup}
          addPrayerTo={sheet.person.id}
          onSave={(n, note, g) => { actions.savePerson(sheet.person.id, n, note, g); setSheet(null); }}
          onDelete={() => { void actions.deletePerson(sheet.person.id); setSheet(null); }}
        />
      )}
    </div>
  );
}

function PrayerCard({ p, index, now, onPrayed }: { p: Prayer; index: PrayerIndex; now: number; onPrayed: () => void }) {
  const answered = p.status === 'answered';
  const who = index.forOf(p);
  const due = p.reminders.some((r) => dueToday(r, now));
  const open = useMatch('/prayer/:id')?.params.id === p.id;
  return (
    <li className={s.card} data-testid="prayer" data-selected={open ? 'true' : undefined}>
      <Link to={`/prayer/${p.id}`} className={s.cardMain} aria-current={open ? 'page' : undefined}>
        <span className={s.cardTitle}>{p.title}</span>
        <span className={s.meta}>
          {who.kind !== 'me' && <span className={s.who}>{index.whoName(p)}</span>}
          {p.verses.map((v) => (
            <span key={`${v.start}-${v.end}`} className={s.scriptureTag}>{passageLabel(v)}</span>
          ))}
          {due && !answered && <span className={s.due}>Reminder today</span>}
        </span>
        {p.details && <span className={s.excerpt}>{p.details}</span>}
        {answered ? (
          p.answerNote && <span className={s.answerNote}>{p.answerNote}</span>
        ) : (
          <span className={s.muted}>
            {p.prayedCount > 0 ? `Prayed ${p.prayedCount} ${p.prayedCount === 1 ? 'time' : 'times'} · ` : ''}
            {ago(p.lastPrayed, now)}
          </span>
        )}
      </Link>
      {!answered && (
        <Button size="sm" variant={prayedToday(p, now) ? 'ghost' : 'tonal'} icon="check" onClick={onPrayed} aria-label={`Prayed for ${p.title}`}>
          Prayed
        </Button>
      )}
    </li>
  );
}
