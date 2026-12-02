import { describe, expect, it } from 'vitest';
import { resolveEmbedComposerFlags } from './embed-composer-flags';

describe('resolveEmbedComposerFlags', () => {
  it('缺省都显示', () => {
    expect(resolveEmbedComposerFlags()).toEqual({ showAttachment: true, showVoice: true });
  });

  it('URL query 可关附件和语音', () => {
    expect(
      resolveEmbedComposerFlags({ search: '?attachment=0&voice=false' }),
    ).toEqual({ showAttachment: false, showVoice: false });
  });

  it('兼容 attach / mic 别名', () => {
    expect(
      resolveEmbedComposerFlags({ search: 'attach=off&mic=no' }),
    ).toEqual({ showAttachment: false, showVoice: false });
  });

  it('PAGE_CONTEXT 显式值覆盖 URL', () => {
    expect(
      resolveEmbedComposerFlags({
        search: '?attachment=0&voice=0',
        pageContext: {
          hostId: 'demo',
          embedMode: 'iframe',
          showAttachment: true,
          showVoice: false,
        },
      }),
    ).toEqual({ showAttachment: true, showVoice: false });
  });
});
