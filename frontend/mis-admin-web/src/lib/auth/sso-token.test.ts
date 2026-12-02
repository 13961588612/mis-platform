import { describe, expect, it } from 'vitest';
import { readSsoTokenFromSearch } from './sso-token';

describe('sso-token', () => {
  it('认 tokenId 与 BABAIBAN_TOKEN，不认 ticket', () => {
    expect(readSsoTokenFromSearch(new URLSearchParams('tokenId=tid'))).toBe('tid');
    expect(readSsoTokenFromSearch(new URLSearchParams('tokenid=tid2'))).toBe('tid2');
    expect(readSsoTokenFromSearch(new URLSearchParams('BABAIBAN_TOKEN=xyz'))).toBe('xyz');
    expect(readSsoTokenFromSearch(new URLSearchParams('babaiban_token=lower'))).toBe('lower');
    expect(readSsoTokenFromSearch(new URLSearchParams('ticket=abc'))).toBe('');
    expect(readSsoTokenFromSearch(new URLSearchParams('ticket=abc&tokenId=tid'))).toBe('tid');
    expect(readSsoTokenFromSearch(new URLSearchParams('BABAIBAN_TOKEN=oa&tokenId=tid'))).toBe('tid');
    expect(readSsoTokenFromSearch(new URLSearchParams('hostId=seeyon-a8'))).toBe('');
  });
});
