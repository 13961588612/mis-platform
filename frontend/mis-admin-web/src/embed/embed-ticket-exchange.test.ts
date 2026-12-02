import { describe, expect, it } from 'vitest';
import { readTicketFromSearch, ticketFingerprint } from './embed-ticket-exchange';

describe('embed-ticket-exchange', () => {
  it('ticketFingerprint 稳定且不含明文', () => {
    const ticket = '-6331871886887794391';
    const fp = ticketFingerprint(ticket);
    expect(fp).toMatch(/^[0-9a-f]+:\d+$/);
    expect(fp.includes(ticket)).toBe(false);
    expect(ticketFingerprint(ticket)).toBe(fp);
  });

  it('readTicketFromSearch 只认 ticket，不认 tokenId', () => {
    expect(readTicketFromSearch(new URLSearchParams('ticket=abc'))).toBe('abc');
    expect(readTicketFromSearch(new URLSearchParams('BABAIBAN_TOKEN=xyz'))).toBe('');
    expect(readTicketFromSearch(new URLSearchParams('tokenId=tid'))).toBe('');
    expect(readTicketFromSearch(new URLSearchParams('tokenId=oa&ticket=std'))).toBe('std');
    expect(readTicketFromSearch(new URLSearchParams('hostId=seeyon-a8'))).toBe('');
  });
});
