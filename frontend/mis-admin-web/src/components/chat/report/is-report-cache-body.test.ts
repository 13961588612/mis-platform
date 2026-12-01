import { describe, expect, it } from 'vitest';
import {
  isNonReportCacheBody,
  pickReportCacheBody,
  stripReportPreamble,
} from './is-report-cache-body';

describe('stripReportPreamble', () => {
  it('hides leading skill-load chatter and keeps the report', () => {
    expect(
      stripReportPreamble(`I'll load the diary report skill first.

## 宜兴城中店 · 2026-11-29 · 经营数据综合分析（日报）

**结论：** 当日主营销售 16.10 万元。`),
    ).toBe(`## 宜兴城中店 · 2026-11-29 · 经营数据综合分析（日报）

**结论：** 当日主营销售 16.10 万元。`);
  });

  it('returns empty while only preamble has arrived', () => {
    expect(stripReportPreamble("I'll load the diary report skill first.")).toBe('');
  });

  it('keeps the cache banner', () => {
    expect(
      stripReportPreamble(`> 来自缓存

I'll load the diary report skill first.

## 宜兴城中店 · 经营数据综合分析（日报）

**结论：** 当日主营销售 16.10 万元。`),
    ).toBe(`> 来自缓存

## 宜兴城中店 · 经营数据综合分析（日报）

**结论：** 当日主营销售 16.10 万元。`);
  });
});

describe('isNonReportCacheBody', () => {
  it('rejects day-report thinking fragment', () => {
    expect(
      isNonReportCacheBody(`I need to load the weekly report skill and calendar to get accurate data.

2026年-46周（11-16 至 11-22）在清单内，上一周为 45 周。现加载品类销售技能取数。`),
    ).toBe(true);
  });

  it('accepts real report markdown', () => {
    expect(
      isNonReportCacheBody(`## 宜兴城中店 · 2026-11-25 · 经营数据综合分析（日报）

**结论：** 当日主营销售 19.43 万元。`),
    ).toBe(false);
  });

  it('accepts report that starts with skill-load chatter', () => {
    expect(
      isNonReportCacheBody(`I'll load the diary report skill first.

## 宜兴城中店 · 2026-11-29 · 经营数据综合分析（日报）

**结论：** 当日主营销售 16.10 万元。`),
    ).toBe(false);
  });

  it('picks the report bubble and skips open-card chatter', () => {
    expect(
      pickReportCacheBody([
        '[ai.report.open_card] 已为您打开「日报」参数卡，请确认参数后生成报告。',
        `I'll load the diary report skill first.

## 宜兴城中店 · 2026-11-29 · 经营数据综合分析（日报）

**结论：** 当日主营销售 16.10 万元。`,
      ]),
    ).toContain('经营数据综合分析');
  });
});
