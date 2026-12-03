import { expect, type Page } from '@playwright/test';
import { resolvePorts } from '../scripts/ports.mjs';

/** Emulator endpoints for this run (EMU_PORT_BASE / VITE_*_EMULATOR_PORT, see scripts/ports.mjs). */
const ports = resolvePorts();
export const AUTH = `http://127.0.0.1:${ports.auth}`;
export const FIRESTORE = `http://127.0.0.1:${ports.firestore}`;
export const PROJECT = ports.projectId;
/** The emulators treat this bearer token as an admin (security rules are bypassed): use it to inspect data. */
export const ADMIN = { Authorization: 'Bearer owner' };

const run = Date.now().toString(36) + Math.random().toString(36).slice(2, 5);

/** A name that is unique per test run, so specs never collide in a shared emulator. */
export function uniqueName(prefix: string): string {
  return `${prefix} ${run}`;
}

export function emailFor(name: string): string {
  return `${name.toLowerCase().replace(/[^a-z0-9]+/g, '.').replace(/^\.|\.$/g, '')}@example.com`;
}

/**
 * Signs in through the Auth emulator's Google popup as `name` (creating the account the first time, picking it from the
 * account list afterwards). Resolves once the app shell is visible. Returns the account's email and uid.
 */
export async function signIn(page: Page, name: string, email = emailFor(name)): Promise<{ email: string; uid: string }> {
  await page.goto('/');
  const popupPromise = page.waitForEvent('popup');
  await page.getByRole('button', { name: 'Sign in with Google' }).click();
  const popup = await popupPromise;
  await popup.waitForLoadState('domcontentloaded');
  await popup.locator('#add-account-button').waitFor();
  const existing = popup.locator('#accounts-list li', { hasText: email });
  if (await existing.count()) {
    await existing.first().click();
  } else {
    await popup.locator('#add-account-button').click();
    await popup.locator('#email-input').fill(email);
    await popup.locator('#display-name-input').fill(name);
    await popup.getByRole('button', { name: /Sign in with Google\.com/i }).click();
  }
  await expect(page.getByRole('navigation', { name: 'Main' })).toBeVisible();
  return { email, uid: await uidOf(email) };
}

export async function uidOf(email: string): Promise<string> {
  const res = await fetch(`${AUTH}/identitytoolkit.googleapis.com/v1/projects/${PROJECT}/accounts:batchGet?maxResults=500`, { headers: ADMIN });
  const { users } = (await res.json()) as { users: { email: string; localId: string }[] };
  const u = users.find((x) => x.email === email);
  if (!u) throw new Error(`No emulator account for ${email}`);
  return u.localId;
}

/** Reads a Firestore document through the emulator REST API (admin), e.g. `adminDoc('users/<uid>/apps/word')`. */
export async function adminDoc(path: string): Promise<{ status: number; fields?: Record<string, any> }> {
  const res = await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/${path}`, { headers: ADMIN });
  const json = (await res.json()) as { fields?: Record<string, any> };
  return { status: res.status, fields: json.fields };
}

/** Lists the documents of a collection through the emulator REST API (admin). */
export async function adminList(path: string): Promise<any[]> {
  const res = await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/${path}`, { headers: ADMIN });
  return ((await res.json()) as { documents?: any[] }).documents ?? [];
}

/** Opens the header account menu (user name, Prayer, Progress, Search, Settings, Sign out). */
export async function openAccountMenu(page: Page): Promise<void> {
  if (!(await page.getByRole('menu', { name: 'Account' }).isVisible())) {
    await page.getByRole('button', { name: 'Account menu' }).click();
  }
  await expect(page.getByRole('menu', { name: 'Account' })).toBeVisible();
}

/** Clicks a tab of the nav island by its label. */
export async function goTab(page: Page, label: 'Today' | 'Read' | 'Listen' | 'Notes' | 'Plans'): Promise<void> {
  await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: label }).click();
}
