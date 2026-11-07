"""Measurement integrity tests with small synthetic timing rows; no device required."""
import unittest
from analyze_frame_diagnostics import analyze, parse_rows

HEADER = "Flags,FrameTimelineVsyncId,IntendedVsync,FrameCompleted,SwapBuffers,GpuCompleted,"


class FrameDiagnosticsParserTest(unittest.TestCase):
    def test_android14_swapped_interval_header_preserves_gpu_and_deadline(self):
        text = "\n".join([HEADER + "FrameDeadline,FrameInterval,FrameStartTime,CommandSubmissionCompleted,",
                          "0,1,2000000000,2040000000,2021000000,2040000000,2050000000,2000100000,16683333,2025000000,"])
        row = parse_rows(text)[0]
        self.assertEqual(row["FrameInterval"], 16_683_333)
        self.assertEqual(row["FrameStartTime"], 2_000_100_000)
        self.assertEqual(row["FrameDeadline"], 2_050_000_000)
        result = analyze(text, 2_000_000_000, 3_000_000_000)
        self.assertEqual(result["frame_stats_interval_header_repairs"], 1)
        self.assertAlmostEqual(result["frame_stats_frame_interval_ms"]["p50"], 16.683333)
        self.assertEqual(result["frame_stats_reported_gpu_ms"]["p50"], 15)
        self.assertEqual(result["frame_stats_total_ms"]["p50"], 40)

    def test_correctly_named_interval_and_start_time_are_unchanged(self):
        text = "\n".join([HEADER + "FrameInterval,FrameStartTime,",
                          "0,1,2000000000,2040000000,2021000000,2040000000,16683333,2000100000,"])
        row = parse_rows(text)[0]
        self.assertEqual(row["FrameInterval"], 16_683_333)
        self.assertEqual(row["FrameStartTime"], 2_000_100_000)
        self.assertEqual(analyze(text, 2_000_000_000, 3_000_000_000)["frame_stats_interval_header_repairs"], 0)

    def test_ambiguous_or_sentinel_interval_fields_are_not_guessed(self):
        text = "\n".join([HEADER + "FrameInterval,FrameStartTime,",
                          "0,1,2000000000,2040000000,2021000000,2040000000,2000100000,0,",
                          "0,2,2100000000,2140000000,2121000000,2140000000,9223372036854775807,16683333,"])
        result = analyze(text, 2_000_000_000, 3_000_000_000)
        self.assertEqual(result["frame_stats_interval_header_repairs"], 0)
        self.assertIsNone(result["frame_stats_frame_interval_ms"]["p50"])

    def test_new_platform_uses_command_submission_instead_of_swap_buffers(self):
        header = HEADER + "CommandSubmissionCompleted,"
        text = "\n".join([header,
                          "0,1,1000000000,1020000000,1010000000,1015000000,1013000000,"])
        result = analyze(text, 1_000_000_000, 2_000_000_000)
        self.assertEqual(result["frame_stats_reported_gpu_ms"]["p50"], 2)
        self.assertEqual(result["frame_stats_reported_gpu_start_fields"]["CommandSubmissionCompleted"], 1)
        self.assertEqual(result["frame_stats_reported_gpu_start_fields"]["SwapBuffers"], 0)

    def test_invalid_submission_timestamp_does_not_fall_back_to_swap_buffers(self):
        text = "\n".join([HEADER + "CommandSubmissionCompleted,",
                          "0,1,1000000000,1020000000,1010000000,1015000000,0,",
                          "0,2,1100000000,1120000000,1110000000,1115000000,9223372036854775807,"])
        result = analyze(text, 1_000_000_000, 2_000_000_000)
        self.assertEqual(result["frame_stats_reported_gpu_valid_rows"], 0)
        self.assertEqual(result["frame_stats_reported_gpu_invalid_rows"], 2)

    def test_suspend_offset_aligns_boottime_window_with_monotonic_frames(self):
        text = "\n".join([HEADER,
                          "0,1,1000000000,1020000000,1010000000,1015000000,",
                          "0,2,900000000,920000000,910000000,915000000,",
                          "0,3,2000000000,2020000000,2010000000,2015000000,"])
        # A physical device has spent 500 seconds suspended since boot.
        result = analyze(text, 501_000_000_000, 502_000_000_000,
                         monotonic_offset_ns=500_000_000_000)
        self.assertEqual(result["frame_stats_valid_rows"], 1)
        self.assertEqual(result["frame_stats_total_ms"]["p50"], 20)
        self.assertEqual(result["frame_stats_reported_gpu_ms"]["p50"], 5)
        self.assertEqual(result["elapsed_s"], 1)
        self.assertEqual(analyze(text, 501_000_000_000, 502_000_000_000)["frame_stats_window_rows"], 0)

    def test_excludes_old_flagged_and_incomplete_frames_and_deduplicates_windows(self):
        rows = ["0,1,1000000000,1020000000,1010000000,1015000000,",
                "1,2,1100000000,1200000000,1110000000,1190000000,",
                "0,3,1200000000,9223372036854775807,1210000000,0,",
                "0,4,100000000,120000000,110000000,115000000,"]
        text = "\n".join([HEADER, *rows, HEADER, rows[0]])
        result = analyze(text, 1_000_000_000, 2_000_000_000)
        self.assertEqual(len(parse_rows(text)), 4)
        self.assertEqual(result["frame_stats_window_rows"], 3)
        self.assertEqual(result["frame_stats_valid_rows"], 1)
        self.assertEqual(result["frame_stats_total_ms"]["p50"], 20)

    def test_histogram_overflow_never_becomes_a_gpu_timing_and_sentinels_are_rejected(self):
        text = "\n".join(["GPU HISTOGRAM: 24ms=1 4950ms=99", HEADER,
                          "0,1,1000000000,1020000000,1010000000,9223372036854775807,",
                          "0,2,1100000000,1120000000,1110000000,0,"])
        result = analyze(text, 1_000_000_000, 2_000_000_000)
        self.assertEqual(result["gpu_histogram_censored_count"], 99)
        self.assertEqual(result["gpu_histogram_censored_lower_bound_ms"], 25)
        self.assertEqual(result["frame_stats_reported_gpu_valid_rows"], 0)
        self.assertIsNone(result["frame_stats_reported_gpu_ms"]["p50"])

    def test_full_window_count_and_ring_buffer_samples_are_kept_separate(self):
        text = "\n".join(["Total frames rendered: 600", "Janky frames: 60 (10.00%)", HEADER,
                          "0,1,1000000000,1020000000,1010000000,1015000000,"])
        result = analyze(text, 1_000_000_000, 11_000_000_000)
        self.assertEqual(result["full_window_approx_fps"], 60)
        self.assertEqual(result["frame_stats_retained_rows"], 1)
        self.assertTrue(result["active_load_eligible"])

    def test_low_rate_idle_is_not_an_active_load_benchmark(self):
        result = analyze("Total frames rendered: 12\n", 0, 6_000_000_000)
        self.assertFalse(result["active_load_eligible"])
        self.assertIsNone(result["frame_stats_total_ms"]["p99"])
        with self.assertRaises(ValueError):
            analyze("", 1, 1)

    def test_zero_frames_does_not_report_gfxinfos_placeholder_percentiles(self):
        result = analyze("Total frames rendered: 0\n50th percentile: 4950ms\n90th percentile: 4950ms\n", 0, 1_000_000_000)
        self.assertFalse(result["active_load_eligible"])
        self.assertIsNone(result["summary_ms"]["p50"])


if __name__ == "__main__":
    unittest.main()
