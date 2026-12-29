#!/usr/bin/env bash
# Fetch the linters that are not Gradle plugins.
#
# They live in the repository root and are gitignored, so a fresh clone has none of them and a working tree never carries a binary.
# Nothing is installed system-wide: no package manager, no sudo, no PATH changes.
#
# None of them is pinned.
# Tracking the latest release means a rule the upstream tool adds is caught the next time anyone runs it, rather than whenever someone remembers to bump a version - and a pin in CI that drifts from what everyone runs locally is worse than no pin at all.
# A copy older than a week is downloaded again, because one that is only fetched when missing never moves after the first run.
# When that download fails the old copy is kept, so being offline does not stop anyone from linting.
#
# This is sourced rather than executed, and CI calls the same scripts that source it, so the download happens in exactly one place for both.
#
#   source "$(dirname "${BASH_SOURCE[0]}")/lib/tools.sh"
#   ensure_ktlint
#   ensure_editorconfig_checker

readonly TOOL_MAX_AGE_DAYS=7

# Whether the tool is present and was downloaded recently enough to use as it is.
tool_is_fresh() {
  [ -x "$1" ] && [ -n "$(find "$1" -mtime "-$TOOL_MAX_AGE_DAYS")" ]
}

# Called when a download failed: succeeds if there is an older copy to fall back on.
tool_fall_back() {
  if [ -x "$1" ]; then
    echo "warning: could not refresh $1, using the existing copy." >&2
    return 0
  fi
  echo "error: could not download $1." >&2
  return 1
}

# editorconfig-checker publishes per-platform tarballs, so the asset name has to be built rather than guessed.
ec_asset() {
  local os arch
  case "$(uname -s)" in
    Linux) os=linux ;;
    Darwin)
      printf 'editorconfig-checker-darwin-all'
      return 0
      ;;
    *)
      echo "error: unsupported OS $(uname -s) for editorconfig-checker" >&2
      return 1
      ;;
  esac
  case "$(uname -m)" in
    x86_64 | amd64) arch=amd64 ;;
    aarch64 | arm64) arch=arm64 ;;
    *)
      echo "error: unsupported architecture $(uname -m) for editorconfig-checker" >&2
      return 1
      ;;
  esac
  printf 'editorconfig-checker-%s-%s' "$os" "$arch"
}

ensure_editorconfig_checker() {
  tool_is_fresh ./editorconfig-checker && return 0

  local asset
  asset="$(ec_asset)" || return 1

  echo "editorconfig-checker missing or older than $TOOL_MAX_AGE_DAYS days, fetching the latest release..." >&2
  # -O so a partial download cannot be left behind as an executable that fails in a confusing way later.
  # Starting with v4.0.0, the archive contains 'editorconfig-checker' at top level rather than 'bin/${asset}'.
  if ! curl -sSLf "https://github.com/editorconfig-checker/editorconfig-checker/releases/latest/download/${asset}.tar.gz" \
    | tar xz -O "editorconfig-checker" > editorconfig-checker.tmp; then
    rm -f editorconfig-checker.tmp
    tool_fall_back ./editorconfig-checker
    return
  fi
  chmod a+x editorconfig-checker.tmp
  mv editorconfig-checker.tmp editorconfig-checker
  echo "editorconfig-checker $(./editorconfig-checker --version) ready" >&2
}

ensure_shellcheck() {
  tool_is_fresh ./shellcheck && return 0

  local arch
  case "$(uname -m)" in
    x86_64 | amd64) arch=x86_64 ;;
    aarch64 | arm64) arch=aarch64 ;;
    *)
      echo "error: unsupported architecture $(uname -m) for shellcheck" >&2
      return 1
      ;;
  esac

  echo "shellcheck missing or older than $TOOL_MAX_AGE_DAYS days, fetching the latest release..." >&2
  # The tarball holds shellcheck-<version>/shellcheck, and the version is in the path, so extract by suffix rather than by full name.
  if ! curl -sSLf "https://github.com/koalaman/shellcheck/releases/download/stable/shellcheck-stable.linux.${arch}.tar.xz" \
    | tar xJ --wildcards -O '*/shellcheck' > shellcheck.tmp; then
    rm -f shellcheck.tmp
    tool_fall_back ./shellcheck
    return
  fi
  chmod a+x shellcheck.tmp
  mv shellcheck.tmp shellcheck
  echo "shellcheck ready" >&2
}

ensure_ktlint() {
  tool_is_fresh ./ktlint && return 0

  echo "ktlint missing or older than $TOOL_MAX_AGE_DAYS days, fetching the latest release..." >&2
  if ! curl -sSLf -o ktlint.tmp https://github.com/pinterest/ktlint/releases/latest/download/ktlint; then
    rm -f ktlint.tmp
    tool_fall_back ./ktlint
    return
  fi
  chmod a+x ktlint.tmp
  mv ktlint.tmp ktlint
  echo "ktlint ready" >&2
}
