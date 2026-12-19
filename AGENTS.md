# AGENTS.md

コミットメッセージはConventional Commitsに準拠し、1コミット = 1論理変更の単位で行う。
タイトルと本文は日本語で記述する。

## Gitフック

- `.githooks/pre-commit`: コミット時に lint (`lintDebug`) を実行する
- `.githooks/commit-msg`: コミットメッセージの形式 (Conventional Commits) を検証する
- `.githooks/pre-push`: push 前にユニットテスト (`testDebugUnitTest`) を実行する

clone 後、初回のみ `mise run hooks` で `core.hooksPath` を `.githooks` に設定すること。
回避するには `git commit --no-verify` / `git push --no-verify` を使う。

