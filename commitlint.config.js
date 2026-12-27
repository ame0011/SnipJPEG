module.exports = {
  extends: ["@commitlint/config-conventional"],
  rules: {
    // 日本語の本文では固有名詞の大文字から始まることが多いため許可する
    "body-case": [0],
    // subject の PascalCase も許可する
    "subject-case": [0],
  },
};
