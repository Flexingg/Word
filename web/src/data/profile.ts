import { doc, getDoc, serverTimestamp, setDoc } from 'firebase/firestore';
import type { User } from 'firebase/auth';
import { db } from '../firebase';

/** Builds the mutable profile fields. Rules require strings, so null becomes ''. */
export function profileFields(user: Pick<User, 'displayName' | 'email' | 'photoURL'>) {
  return {
    displayName: user.displayName ?? '',
    email: user.email ?? '',
    photoURL: user.photoURL ?? '',
  };
}

/**
 * Creates `users/{uid}` on first sign-in (createdAt = server time, set once), otherwise
 * refreshes the profile fields and lastSeenAt without touching createdAt.
 */
export async function ensureProfile(user: User): Promise<void> {
  const ref = doc(db, 'users', user.uid);
  const snap = await getDoc(ref);
  const fields = profileFields(user);
  if (!snap.exists()) {
    await setDoc(ref, {
      ...fields,
      createdAt: serverTimestamp(),
      lastSeenAt: serverTimestamp(),
      apps: { word: true },
    });
  } else {
    await setDoc(
      ref,
      { ...fields, lastSeenAt: serverTimestamp(), apps: { word: true } },
      { merge: true },
    );
  }
}
