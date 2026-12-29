from __future__ import annotations

from dataclasses import dataclass
from typing import Literal

from pydantic import BaseModel, Field

NoticeCategory = Literal[
    "advertisement",
    "selection_list",
    "waiting_list",
    "exam_update",
    "admit_card",
    "answer_key",
    "dv_notice",
    "date_extension",
    "syllabus",
    "result",
    "general",
]

CATEGORY_TO_ANDROID_CHANNEL: dict[str, str] = {
    "advertisement": "suneha_advertisements",
    "date_extension": "suneha_advertisements",
    "selection_list": "suneha_results",
    "waiting_list": "suneha_results",
    "result": "suneha_results",
    "exam_update": "suneha_exam_updates",
    "admit_card": "suneha_exam_updates",
    "answer_key": "suneha_exam_updates",
    "dv_notice": "suneha_exam_updates",
    "syllabus": "suneha_general",
    "general": "suneha_general",
}


@dataclass(frozen=True)
class ScrapedNotice:
    id: str
    site_key: str
    source_id: str
    official_url: str
    raw_title: str
    hint_category: NoticeCategory
    hint_date: str | None = None


@dataclass(frozen=True)
class PdfInspection:
    data: bytes
    sha256: str
    size_bytes: int
    page_count: int
    is_scanned: bool
    extracted_text: str
    last_modified: str | None = None


class NoticeSummary(BaseModel):
    """Structured extraction schema enforced for Gemini Structured Outputs."""

    category: NoticeCategory = Field(
        description=(
            "Best-matching category: advertisement, selection_list, waiting_list, "
            "exam_update, admit_card, answer_key, dv_notice, date_extension, "
            "syllabus, result, or general."
        )
    )
    advt_number: str | None = Field(
        default=None,
        description="Advertisement notification number if mentioned, e.g. '17 of 2026'.",
    )
    issued_date: str | None = Field(
        default=None,
        description="Date the notice was issued in strict YYYY-MM-DD format, or null if unclear.",
    )
    apply_start_date: str | None = Field(
        default=None,
        description="Online application opening date in YYYY-MM-DD format, or null if not applicable.",
    )
    apply_end_date: str | None = Field(
        default=None,
        description="Last/closing date for online application (or extended date) in YYYY-MM-DD format.",
    )
    event_date: str | None = Field(
        default=None,
        description=(
            "Scheduled exam start date, Document Verification (DV) start date, "
            "or key event start date in YYYY-MM-DD format, or null if not applicable."
        ),
    )
    total_posts: int | None = Field(
        default=None,
        description="Total number of posts advertised or covered if explicitly stated.",
    )
    fee_summary: str | None = Field(
        default=None,
        description="Concise application fee string, e.g. '₹700 (General) / ₹600 (SC/ST/EWS)'.",
    )
    departments: list[str] = Field(
        default_factory=list,
        description="Short department names mentioned (max 5), e.g. ['Home Department', 'Health & Medical Education'].",
    )
    qualifications: list[str] = Field(
        default_factory=list,
        description="Key prescribed qualifications (max 5), e.g. ['10+2 Science', 'Graduate', 'B.Tech Civil'].",
    )
    cadres: list[str] = Field(
        default_factory=list,
        description="Cadres covered (max 5), e.g. ['UT', 'Divisional Jammu', 'District Reasi'].",
    )
    notification_title: str = Field(
        description="Short punchy push-notification headline (under 65 characters), e.g. 'JKSSB Advt 17/2026: 187 J&K Police Constable Posts'."
    )
    one_line_summary: str = Field(
        description=(
            "Single concise line (under 180 characters) summarizing the most important facts "
            "(posts, qualification/dept, key dates) for a mobile notification."
        )
    )
    detailed_summary: str = Field(
        description="Clear, factual 3-6 sentence or bulleted summary in plain Markdown for the app detail screen."
    )
    highlights: list[str] = Field(
        default_factory=list,
        description="3 to 6 short factual key-point strings (e.g. 'Apply: 30 Jan – 28 Feb 2027', '187 UT Cadre posts').",
    )
