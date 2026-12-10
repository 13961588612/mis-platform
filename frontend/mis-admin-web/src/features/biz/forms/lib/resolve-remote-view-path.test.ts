import { describe, expect, it } from 'vitest';
import { resolveRemoteViewPath } from './resolve-remote-view-path';

describe('resolveRemoteViewPath', () => {
  it('substitutes placeholders', () => {
    expect(
      resolveRemoteViewPath(
        '/forms/{formCode}/view/{recordId}?instanceId={instanceId}&mode=readonly',
        { formCode: 'SPM_WF_DEMO', recordId: '12', instanceId: '99' },
      ),
    ).toBe('/forms/SPM_WF_DEMO/view/12?instanceId=99&mode=readonly');
  });

  it('encodes special chars', () => {
    expect(
      resolveRemoteViewPath('/x?id={recordId}', { recordId: 'a b' }),
    ).toBe('/x?id=a%20b');
  });
});
