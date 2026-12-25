# Archive samples for the tests

Small, made-up archives from PR #32 (its `tools/fixtures/make_archive_fixtures.py` made them): the
formats Fylz opens, damaged ones, one with a DOS file name, and under `hostile/` ones that try to write
outside their folder. `crates/fylz-files/src/archive_tests.rs` says what each has to do.
