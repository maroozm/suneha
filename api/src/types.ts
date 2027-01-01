export const VALID_CATEGORIES = [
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
] as const;

export type NoticeCategory = (typeof VALID_CATEGORIES)[number];

export interface SourceRow {
  id: string;
  site_key: string;
  display_name: string;
  source_url: string;
  last_modified_header: string | null;
  last_etag: string | null;
  last_content_length: number | null;
  last_head_checked_at: string | null;
  last_checked_at: string | null;
  last_changed_at: string | null;
  consecutive_failures: number;
  last_error: string | null;
  enabled: number;
}

export interface WatcherStateRow {
  key: string;
  last_dispatched_at: string | null;
  last_dispatch_reason: string | null;
  last_dispatch_status: number | null;
  updated_at: string;
}

export interface NoticeRow {
  id: string;
  site_key: string;
  source_id: string;
  official_url: string;
  raw_title: string;
  category: string;
  advt_number: string | null;
  issued_date: string | null;
  apply_start_date: string | null;
  apply_end_date: string | null;
  event_date: string | null;
  total_posts: number | null;
  fee_summary: string | null;
  departments_json: string;
  qualifications_json: string;
  cadres_json: string;
  notification_title: string;
  one_line_summary: string;
  detailed_summary: string | null;
  highlights_json: string;
  ai_summarized: number;
  ai_model: string | null;
  pdf_r2_key: string | null;
  pdf_sha256: string | null;
  pdf_last_modified: string | null;
  pdf_size_bytes: number | null;
  pdf_page_count: number | null;
  pdf_is_scanned: number;
  notified_at: string | null;
  removed_at?: string | null;
  missing_checks?: number;
  last_verified_at?: string | null;
  discovered_at: string;
  updated_at: string;
}

export interface NoticeDto {
  id: string;
  site_key: string;
  source_id: string;
  official_url: string;
  cached_pdf_url: string | null;
  raw_title: string;
  category: string;
  advt_number: string | null;
  issued_date: string | null;
  apply_start_date: string | null;
  apply_end_date: string | null;
  event_date: string | null;
  total_posts: number | null;
  fee_summary: string | null;
  departments: string[];
  qualifications: string[];
  cadres: string[];
  notification_title: string;
  one_line_summary: string;
  detailed_summary: string | null;
  highlights: string[];
  ai_summarized: boolean;
  ai_model: string | null;
  pdf_sha256: string | null;
  pdf_size_bytes: number | null;
  pdf_page_count: number | null;
  pdf_is_scanned: boolean;
  is_removed: boolean;
  removed_at: string | null;
  discovered_at: string;
  updated_at: string;
}

export interface NoticeAuditResultItem {
  id: string;
  status: "alive" | "missing" | "error";
}

export interface NoticeAuditResultsPayload {
  results: NoticeAuditResultItem[];
  confirm_threshold?: number;
}

export interface UpsertNoticePayload {
  id: string;
  site_key: string;
  source_id: string;
  official_url: string;
  raw_title: string;
  category: string;
  advt_number?: string | null;
  issued_date?: string | null;
  apply_start_date?: string | null;
  apply_end_date?: string | null;
  event_date?: string | null;
  total_posts?: number | null;
  fee_summary?: string | null;
  departments?: string[];
  qualifications?: string[];
  cadres?: string[];
  notification_title: string;
  one_line_summary: string;
  detailed_summary?: string | null;
  highlights?: string[];
  ai_summarized?: boolean;
  ai_model?: string | null;
  pdf_r2_key?: string | null;
  pdf_sha256?: string | null;
  pdf_last_modified?: string | null;
  pdf_size_bytes?: number | null;
  pdf_page_count?: number | null;
  pdf_is_scanned?: boolean;
  clear_pdf?: boolean;
  mark_notified?: boolean;
}

export interface SyncStatusPayload {
  started_at: string;
  status: "ok" | "not_modified" | "error";
  last_modified_header?: string | null;
  last_etag?: string | null;
  last_content_length?: number | null;
  items_found?: number;
  items_new?: number;
  items_updated?: number;
  error_message?: string | null;
}
