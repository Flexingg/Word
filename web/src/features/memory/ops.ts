/** Writes for memory verse cards (Android `MemoryRepository.add / delete / resetProgress`). */
import { put, remove } from '../../data';
import { newVerseCard } from '../../lib/catechism/cards';
import { memorizeVerse, track, type CardDoc } from '../catechism/ops';

export { memorizeVerse };

/** Soft-deletes the card ("Removed from memory verses"); its review log stays. */
export const removeCard = (uid: string, id: string): void => {
  track(remove(uid, 'memoryCards', id));
};

/** Makes the card brand new again (keeps the verse, `created` and the review log), as Android `resetProgress`. */
export function resetCard(uid: string, card: CardDoc, now = Date.now()): void {
  const fresh = newVerseCard(card.verseStart, card.verseEnd, now);
  track(put(uid, 'memoryCards', { ...(card.kind ? { kind: card.kind } : {}), ...fresh }, card.id));
}
