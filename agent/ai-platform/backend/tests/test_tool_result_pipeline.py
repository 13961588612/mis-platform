"""成文压缩管道：Catalog 加载、品类 TOP、透传、下钻切片。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest
from openharness.tools.base import BaseTool, ToolExecutionContext, ToolResult
from pydantic import BaseModel, Field

from src.agent.config import AgentConfig
from src.runtime.tool_catalog import ToolCatalogBundle, load_tool_catalog_bundle
from src.runtime.tool_result_compress import maybe_compress_output
from src.runtime.tool_result_pipeline import (
    ArtifactSliceInput,
    ReadToolArtifactSliceTool,
    ToolResultPipeline,
    format_pack_for_log,
    loaded_skill_ids,
    persist_tool_artifact,
    remember_loaded_skill,
)


def _category_payload(n: int = 12) -> dict:
    items = []
    for i in range(n):
        items.append(
            {
                "time": {"role": "previous", "key": "2026年-46周"},
                "categoryId": str(100 + i),
                "categoryName": f"类目{i}",
                "mainSaleAmt": 10000 * (n - i),
                "frontMarginRateExTax": 0.12,
                "lossRateAbs": 0.01,
                "promoSalesRatio": 0.5,
            }
        )
        items.append(
            {
                "time": {"role": "current", "key": "2026年-47周"},
                "categoryId": str(100 + i),
                "categoryName": f"类目{i}",
                "mainSaleAmt": 20000 * (n - i) + 100,
                "frontMarginRateExTax": 0.123,
                "lossRateAbs": 0.02,
                "promoSalesRatio": 0.55,
            }
        )
    return {
        "meta": {"period": "week", "notice": None, "categoryLevel": "大类"},
        "summary": None,
        "items": items,
    }


def test_runtime_catalog_parsed_from_yaml() -> None:
    cfg = AgentConfig.from_yaml_dict(
        {
            "agent": {"name": "spm-report"},
            "runtime": {
                "allowed_tools": ["skill"],
                "catalog": {
                    "enabled": True,
                    "api": "catalog/api-catalog.yaml",
                    "compress": "catalog/compress-profiles.yaml",
                },
            },
        }
    )
    assert cfg.runtime.catalog.enabled is True
    assert cfg.runtime.catalog.api == "catalog/api-catalog.yaml"


def test_load_spm_catalog_bundle() -> None:
    agent_dir = (
        Path(__file__).resolve().parents[2] / "configs" / "agents" / "spm-report"
    )
    cfg = AgentConfig.from_yaml_dict(
        {
            "agent": {"name": "spm-report"},
            "runtime": {
                "catalog": {
                    "enabled": True,
                    "api": "catalog/api-catalog.yaml",
                    "compress": "catalog/compress-profiles.yaml",
                }
            },
        }
    )
    cfg.agent_id = "spm-report"
    cfg.config_path = str(agent_dir / "agent.yaml")
    bundle = load_tool_catalog_bundle(cfg)
    assert bundle.enabled is True
    assert bundle.api_entry("getShopCategoryOverview") is not None
    assert bundle.api_entry("getShopCategoryOverview").compress is True
    assert bundle.api_entry("listYearWeeks").compress is False
    profile = bundle.resolve_profile(
        "getShopCategoryOverview",
        ["sm-report-router", "sm-shop-ops-category-report"],
    )
    assert profile is not None
    assert profile.top_n == 10
    assert profile.skill_id == "sm-shop-ops-category-report"


def test_category_overview_compresses_to_top10() -> None:
    agent_dir = (
        Path(__file__).resolve().parents[2] / "configs" / "agents" / "spm-report"
    )
    cfg = AgentConfig.from_yaml_dict(
        {
            "agent": {"name": "spm-report"},
            "runtime": {"catalog": {"enabled": True}},
        }
    )
    cfg.config_path = str(agent_dir / "agent.yaml")
    bundle = load_tool_catalog_bundle(cfg)
    raw = json.dumps(_category_payload(12), ensure_ascii=False)
    packed = maybe_compress_output(
        raw,
        bundle=bundle,
        api_name="getShopCategoryOverview",
        skill_ids=["sm-shop-ops-category-report"],
        artifact_id="art-1",
    )
    data = json.loads(packed)
    assert data["compressed"] is True
    assert data["artifactId"] == "art-1"
    assert len(data["rows"]) == 10
    assert data["omitted"] == 2
    assert data["rows"][0]["categoryName"] == "类目0"
    assert data["rows"][0]["mainSaleAmt"] == 24.01
    # 类目0 本期主营 240100 元 → 24.01 万元
    assert "items" not in data
    assert len(packed) < len(raw)


def test_discount_compress_keeps_disc_fields() -> None:
    agent_dir = (
        Path(__file__).resolve().parents[2] / "configs" / "agents" / "spm-report"
    )
    cfg = AgentConfig.from_yaml_dict(
        {
            "agent": {"name": "spm-report"},
            "runtime": {"catalog": {"enabled": True}},
        }
    )
    cfg.config_path = str(agent_dir / "agent.yaml")
    bundle = load_tool_catalog_bundle(cfg)
    raw = json.dumps(
        {
            "meta": {"period": "week"},
            "summary": None,
            "items": [
                {
                    "time": {"role": "current"},
                    "storeId": "6001",
                    "storeName": "测试店",
                    "totalDiscAmt": 123000,
                    "promoDiscAmt": 80000,
                    "clearanceDiscAmt": 43000,
                    "turnoverAmt": 1000000,
                    "totalDiscRate": 0.123,
                }
            ],
        },
        ensure_ascii=False,
    )
    packed = json.loads(
        maybe_compress_output(
            raw,
            bundle=bundle,
            api_name="getDiscountStructure",
            skill_ids=["sm-shop-ops-diary-report"],
            artifact_id="art-d",
        )
    )
    assert packed["metrics"]["totalDiscAmt"] == 12.3
    assert packed["metrics"]["promoDiscAmt"] == 8.0


def test_sale_overview_keeps_multi_store_rows() -> None:
    agent_dir = (
        Path(__file__).resolve().parents[2] / "configs" / "agents" / "spm-report"
    )
    cfg = AgentConfig.from_yaml_dict(
        {
            "agent": {"name": "spm-report"},
            "runtime": {"catalog": {"enabled": True}},
        }
    )
    cfg.config_path = str(agent_dir / "agent.yaml")
    bundle = load_tool_catalog_bundle(cfg)
    raw = json.dumps(
        {
            "items": [
                {
                    "time": {"role": "current"},
                    "storeId": "6001",
                    "storeName": "甲店",
                    "mainSaleAmt": 100000,
                },
                {
                    "time": {"role": "current"},
                    "storeId": "6002",
                    "storeName": "乙店",
                    "mainSaleAmt": 200000,
                },
            ]
        },
        ensure_ascii=False,
    )
    packed = json.loads(
        maybe_compress_output(
            raw,
            bundle=bundle,
            api_name="getShopSaleOverview",
            skill_ids=[],
            artifact_id="art-s",
        )
    )
    assert packed["storeCount"] == 2
    names = {row["metrics"]["storeName"] for row in packed["rows"]}
    assert names == {"甲店", "乙店"}


def test_format_pack_for_log_pretty_prints_json() -> None:
    text = format_pack_for_log('{"compressed":true,"kind":"sale_overview"}')
    assert '"kind": "sale_overview"' in text
    clipped = format_pack_for_log("abcdefghij", limit=4)
    assert clipped == "abcd…"


def test_loaded_skills_survive_metadata_copy(tmp_path: Path) -> None:
    first = ToolExecutionContext(cwd=tmp_path, metadata={"session_id": "sess-skill"})
    remember_loaded_skill(first, "sm-shop-ops-category-report")
    copied = ToolExecutionContext(cwd=tmp_path, metadata={"session_id": "sess-skill"})
    assert loaded_skill_ids(copied) == ["sm-shop-ops-category-report"]


def test_calendar_api_not_compressed() -> None:
    bundle = ToolCatalogBundle(enabled=True)
    raw = json.dumps({"items": [{"ordWeek": "2026年-47周"}]}, ensure_ascii=False)
    out = maybe_compress_output(
        raw,
        bundle=bundle,
        api_name="listYearWeeks",
        skill_ids=[],
        artifact_id="x",
    )
    assert out == raw


@pytest.mark.asyncio
async def test_drill_slice_filters_category(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("OPENHARNESS_DATA_DIR", str(tmp_path))
    raw = json.dumps(_category_payload(3), ensure_ascii=False)
    artifact_id = persist_tool_artifact(
        raw,
        tool_name="mcp__mcp-sm-api-suite__callShopCategorySaleApi",
        session_id="sess-1",
        api_name="getShopCategoryOverview",
    )
    tool = ReadToolArtifactSliceTool(ToolCatalogBundle(enabled=True, drill_max_rows=15))
    ctx = ToolExecutionContext(cwd=tmp_path, metadata={"session_id": "sess-1"})
    result = await tool.execute(
        ArtifactSliceInput(artifactId=artifact_id, categoryName="类目1"),
        ctx,
    )
    assert result.is_error is False
    data = json.loads(result.output)
    assert data["rowCount"] == 1
    assert data["rows"][0]["categoryName"] == "类目1"


@pytest.mark.asyncio
async def test_drill_rejects_other_session(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("OPENHARNESS_DATA_DIR", str(tmp_path))
    artifact_id = persist_tool_artifact(
        json.dumps(_category_payload(2), ensure_ascii=False),
        tool_name="mcp",
        session_id="sess-a",
        api_name="getShopCategoryOverview",
    )
    tool = ReadToolArtifactSliceTool(ToolCatalogBundle(enabled=True))
    ctx = ToolExecutionContext(cwd=tmp_path, metadata={"session_id": "sess-b"})
    result = await tool.execute(ArtifactSliceInput(artifactId=artifact_id), ctx)
    assert result.is_error is True


class _SaleInput(BaseModel):
    model_config = {"populate_by_name": True}

    api_name: str = Field(..., alias="apiName")
    params: dict = Field(default_factory=dict)


class _FakeSaleTool(BaseTool):
    name = "mcp__mcp-sm-api-suite__callShopSaleApi"
    description = "fake"
    input_model = _SaleInput

    def __init__(self, output: str) -> None:
        self._output = output

    async def execute(
        self, arguments: BaseModel, context: ToolExecutionContext
    ) -> ToolResult:
        del arguments, context
        return ToolResult(output=self._output)


@pytest.mark.asyncio
async def test_pipeline_persists_and_compresses(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("OPENHARNESS_DATA_DIR", str(tmp_path))
    agent_dir = (
        Path(__file__).resolve().parents[2] / "configs" / "agents" / "spm-report"
    )
    cfg = AgentConfig.from_yaml_dict(
        {
            "agent": {"name": "spm-report"},
            "runtime": {"catalog": {"enabled": True}},
        }
    )
    cfg.config_path = str(agent_dir / "agent.yaml")
    bundle = load_tool_catalog_bundle(cfg)
    raw = json.dumps(
        {
            "items": [
                {
                    "time": {"role": "current"},
                    "storeId": "6001",
                    "storeName": "测试店",
                    "mainSaleAmt": 500000,
                    "ticketCount": 10,
                    "ticketPrice": 50,
                }
            ]
        },
        ensure_ascii=False,
    )
    pipeline = ToolResultPipeline(_FakeSaleTool(raw), bundle)
    ctx = ToolExecutionContext(cwd=tmp_path, metadata={"session_id": "sess-p"})
    result = await pipeline.execute(
        _SaleInput(api_name="getShopSaleOverview", params={"storeIds": "6001"}),
        ctx,
    )
    assert result.is_error is False
    packed = json.loads(result.output)
    assert packed["compressed"] is True
    assert packed["metrics"]["mainSaleAmt"] == 50.0
    artifact_id = packed["artifactId"]
    assert (tmp_path / "tool_artifacts" / f"{artifact_id}.txt").is_file()
