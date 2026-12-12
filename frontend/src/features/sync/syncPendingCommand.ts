import type { Command } from './syncAdminModel';

const slot = 'ctsv.sync.pending';
const lifetime = 30 * 60 * 1000;
let localKey: string | undefined;

// A popup inherits sessionStorage but starts with its own history entry. Bind a
// one-way owner digest to that entry so a reload of the popup cannot claim a copy.
export function bindPopup(ticket: Ticket) {
  if (window.opener && history.state?.syncOwner !== ticket.owner) {
    history.replaceState({ ...history.state, syncOwner: ticket.owner }, '');
  }
}
export interface Ticket { key: string; fingerprint: string; owner: string; expires: number }

async function hash(parts: unknown[]) {
  const bytes = new TextEncoder().encode(JSON.stringify(parts));
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(digest), n => n.toString(16).padStart(2, '0')).join('');
}

// Never persist the reason, scope, account identifier, credentials or a permission snapshot.
export async function issue(account: string, request: Command): Promise<Ticket> {
  const key = crypto.randomUUID();
  return {
    key, expires: Date.now() + lifetime, owner: await hash([key, account]),
    fingerprint: await hash([key, account, 'POST', request.path, request.body]),
  };
}
function valid(ticket: Ticket) {
  return !!ticket && /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/.test(ticket.key)
    && Number.isSafeInteger(ticket.expires) && ticket.expires > Date.now() && ticket.expires <= Date.now() + lifetime;
}
export async function matches(ticket: Ticket, account: string, request: Command) {
  return valid(ticket) && ticket.fingerprint === await hash([ticket.key, account, 'POST', request.path, request.body]);
}
export async function restore(account: string): Promise<Ticket | null> {
  try {
    const ticket = JSON.parse(sessionStorage.getItem(slot) ?? 'null');
    // A newly opened tab can inherit a snapshot of its opener's sessionStorage.
    const inherited = window.opener && ticket?.key !== localKey && history.state?.syncOwner !== ticket?.owner;
    if (!inherited && valid(ticket) && ticket.owner === await hash([ticket.key, account])) {
      localKey = ticket.key;
      return ticket;
    }
    discard(ticket);
  } catch { /* Storage can be disabled. In-memory recovery still works. */ }
  return null;
}
export function remember(ticket: Ticket) {
  localKey = ticket.key;
  try {
    bindPopup(ticket);
    sessionStorage.setItem(slot, JSON.stringify(ticket));
    return true;
  }
  catch { return false; }
}
export function discard(ticket: Ticket | null) {
  try {
    if (ticket && JSON.parse(sessionStorage.getItem(slot) ?? 'null')?.key === ticket.key) {
      sessionStorage.removeItem(slot);
      localKey = undefined;
      if (history.state?.syncOwner === ticket.owner) {
        const { syncOwner, ...rest } = history.state;
        history.replaceState(rest, '');
      }
    }
  } catch { /* Unavailable storage. */ }
}
