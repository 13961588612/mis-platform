/**
 * 与后端 AiReportRuntimeService#isNonReportCacheBody / stripReportPreamble 对齐：
 * 文首「加载技能」开场白在展示时剥掉；中途思考碎片 / 开卡提示不得进成文缓存。
 */

const CACHE_BANNER = '> 来自缓存';

function isPreambleLine(line: string): boolean {
  const t = line.trim();
  if (!t) return false;
  const lower = t.toLowerCase();
  if (/^i('ll| will| need to) load\b/.test(lower)) return true;
  if (/^load the (diary|weekly|monthly) report\b/.test(lower)) return true;
  if (/\bskill first\b/.test(lower)) return true;
  if (t.startsWith('现加载')) return true;
  if (t.includes('已为您打开') && t.includes('参数卡')) return true;
  if (t.includes('[ai.report.open_card')) return true;
  return false;
}

/**
 * 从文首连续剥掉加载技能 / 开卡短句，保留「来自缓存」横幅与成文正文。
 * 流式过程中若只到开场白，返回空串，调用方应继续显示「正在思考」。
 */
export function stripReportPreamble(contentMd: string | null | undefined): string {
  let t = (contentMd ?? '').replace(/\r\n/g, '\n');
  let cacheBanner = '';
  const trimmed = t.trimStart();
  if (trimmed.startsWith(CACHE_BANNER)) {
    const start = t.indexOf(CACHE_BANNER);
    const nl = t.indexOf('\n', start);
    if (nl < 0) {
      return t.trim();
    }
    cacheBanner = t.slice(start, nl).trimEnd();
    t = t.slice(nl + 1);
  }
  const lines = t.split('\n');
  let i = 0;
  while (i < lines.length) {
    const line = lines[i] ?? '';
    if (line.trim().length === 0 || isPreambleLine(line)) {
      i += 1;
      continue;
    }
    break;
  }
  const rest = lines.slice(i).join('\n').trim();
  if (cacheBanner) {
    return rest ? `${cacheBanner}\n\n${rest}` : cacheBanner;
  }
  return rest;
}

export function isNonReportCacheBody(contentMd: string | null | undefined): boolean {
  let t = stripReportPreamble(contentMd);
  if (t.startsWith(CACHE_BANNER)) {
    const nl = t.indexOf('\n');
    t = nl >= 0 ? t.slice(nl + 1).trim() : '';
  }
  if (
    t.includes('参数卡') ||
    t.includes('模拟执行') ||
    t.includes('模拟结果') ||
    t.includes('[ai.report.open_card')
  ) {
    return true;
  }
  const looksLikeReport =
    t.includes('##') || t.includes('结论') || t.includes('万元') || t.includes('经营数据');
  if (looksLikeReport) return false;
  return true;
}

/** 从本轮助手气泡里取出可回写缓存的成文（倒序，已剥开场白）。 */
export function pickReportCacheBody(
  contents: Array<string | null | undefined>,
): string | undefined {
  for (let i = contents.length - 1; i >= 0; i -= 1) {
    const body = stripReportPreamble(contents[i]);
    if (body && !isNonReportCacheBody(body)) return body;
  }
  return undefined;
}
