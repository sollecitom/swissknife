# Core Test Utils

Test factories, assertions, and stubs for core domain types: currency, email, text (Name), file content, duration stubs, and a `LocalPod` test abstraction. `RecordingProcessHalter` stands in for the process's halter in tests: it records each halt and never exits, and `assertNoHalts()` fails a test that halted unexpectedly.
