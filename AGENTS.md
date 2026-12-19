# AGENTS.md

コミットメッセージはConventional Commitsに準拠し、1コミット = 1論理変更の単位で行う。
タイトルと本文は日本語で記述する。

## Gitフック

`.githooks/pre-commit` がコミット時に lint (`lintDebug`) を実行する。
clone 後、初回のみ `mise run hooks` で `core.hooksPath` を `.githooks` に設定すること。
lint を回避してコミットするには `git commit --no-verify` を使う。
