import { toast } from '../../lib/stores';
import { useMemo } from 'react';
import { useCollection, useWriter, type PrayerData } from '../../data';
import { PrayerIndex, type Group, type Prayer } from '../../lib/prayer/model';

/** Live prayers, people and groups plus the grouping index and the combined sync state. */
export function usePrayerData() {
  const p = useCollection('prayers');
  const people = useCollection('prayerPeople');
  const groups = useCollection('prayerGroups');
  const index = useMemo(() => new PrayerIndex(p.docs, people.docs, [...groups.docs].sort((a, b) => a.sort - b.sort)), [p.docs, people.docs, groups.docs]);
  return {
    index,
    loading: p.loading || people.loading || groups.loading,
    fromCache: p.fromCache || people.fromCache || groups.fromCache,
    hasPendingWrites: p.hasPendingWrites || people.hasPendingWrites || groups.hasPendingWrites,
  };
}

export function blankPrayer(over: Partial<PrayerData> & { title: string }): PrayerData {
  return { details: '', status: 'active', answerNote: '', prayedCount: 0, verses: [], reminders: [], ...over };
}

/** Writes shared by the list, the editor and the pray-now flow. */
export function usePrayerActions(index: PrayerIndex) {
  const prayers = useWriter('prayers');
  const people = useWriter('prayerPeople');
  const groups = useWriter('prayerGroups');

  return useMemo(
    () => ({
      /** Increments the prayed count and stamps lastPrayed. */
      prayed(p: Pick<Prayer, 'id' | 'prayedCount'>) {
        return prayers.patch(p.id, { prayedCount: p.prayedCount + 1, lastPrayed: Date.now() });
      },
      savePerson(id: string | undefined, name: string, note: string, groupIds: string[]): string {
        const data = { name: name.trim(), note: note.trim(), groupIds };
        if (id) {
          void people.patch(id, data).catch(() => toast('Could not save person', { kind: 'error' }));
          return id;
        }
        const result = people.put(data);
        void result.done.catch(() => toast('Could not add person', { kind: 'error' }));
        return result.id;
      },
      setMembers(groupId: string, changes: Map<string, boolean>) {
        for (const [id, include] of changes) {
          const person = index.peopleById.get(id);
          if (!person || person.groupIds.includes(groupId) === include) continue;
          const groupIds = include ? [...person.groupIds, groupId] : person.groupIds.filter((g) => g !== groupId);
          void people.patch(id, { groupIds }).catch(() => toast(`Could not update ${person.name}’s groups`, { kind: 'error' }));
        }
      },
      /** Removes a person; their prayers stay and move to the prayer life of the user. */
      deletePerson(id: string) {
        const updates = index.all.filter((p) => p.personId === id).map((p) => prayers.patch(p.id, { personId: undefined }));
        return Promise.all([...updates, people.remove(id)]).catch(() => toast('Could not finish removing this person. Check your list.', { kind: 'error' }));
      },
      addGroup(name: string): string | undefined {
        const n = name.trim();
        if (!n || index.groups.some((g: Group) => g.name.toLowerCase() === n.toLowerCase())) return undefined;
        return groups.put({ name: n, sort: Math.max(-1, ...index.groups.map((g) => g.sort)) + 1 }).id;
      },
      renameGroup(g: Group, name: string) {
        if (name.trim()) void groups.patch(g.id, { name: name.trim() });
      },
      deleteGroup(id: string) {
        const members = index.people.filter((p) => p.groupIds.includes(id));
        const linked = index.all.filter((p) => p.groupId === id);
        return Promise.all([
          ...members.map((p) => people.patch(p.id, { groupIds: p.groupIds.filter((x) => x !== id) })),
          ...linked.map((p) => prayers.patch(p.id, { groupId: undefined })),
          groups.remove(id),
        ]).catch(() => toast('Could not finish removing this group. Check your list.', { kind: 'error' }));
      },
    }),
    [prayers, people, groups, index],
  );
}
