#!/usr/bin/env bash
# Publish muntabot to fileadmin. NOTE: every step must fail LOUDLY -- without set -e a
# failed build used to sail on and scp whatever stale main.js happened to be in target/,
# so a broken build published silently as a successful one.
set -euo pipefail

sbt --client "clean;fullLinkJS"
# auto-translate.sc writes data-en.scala and concept-headings-En-GENERATED.scala.
# It does NOT write the English heading labels: since 2026-08-22 introprog owns
# heading-translate-GENERATED.scala and `sbt syncMuntabot` over there delivers it here.
# If those labels look stale, the fix is in introprog, not in this script.
scala-cli run auto-translate.sc
sbt --client "fullLinkJS"

# Do NOT pin the Scala version in this path: it moves whenever the project bumps Scala,
# and a hardcoded one fails the cp -- which, before set -e, meant publishing the previous
# bundle with no error shown at all.
MAIN_JS=$(ls target/scala-*/muntabot-opt/main.js)
[ -f "$MAIN_JS" ] || { echo "expected exactly one built main.js, found: $MAIN_JS" >&2; exit 1; }
cp "$MAIN_JS" public/.

# fileadmin.cs.lth.se is only reachable from the LU network or via VPN (since 2026-12). Off VPN,
# ssh/scp do not fail fast: they wait for the TCP timeout, often a minute or more per call. So probe
# the ssh port first, with a 5 s limit, and skip the fileadmin copy with a hint instead of hanging.
# A plain TCP probe tests the network only, not login, so it works with any ssh auth setup.
# The if-test keeps set -e from aborting on a failed probe. ConnectTimeout on ssh/scp guards
# against a connection that dies after the probe.
if timeout 5 bash -c '</dev/tcp/fileadmin.cs.lth.se/22' 2>/dev/null
then
  ssh -o ConnectTimeout=10 "$LUCATID@fileadmin.cs.lth.se" mkdir -p pgk/muntabot
  scp -o ConnectTimeout=10 public/* "$LUCATID@fileadmin.cs.lth.se:pgk/muntabot/."
else
  echo "!!! fileadmin.cs.lth.se is not reachable: turn on LU VPN (or use the LU network) and re-run." >&2
  echo "    SKIPPING the fileadmin copy; the GitHub Pages step below still runs." >&2
fi

# Also publish to GitHub Pages. Since 2026-12 fileadmin.cs.lth.se is only reachable from the LU
# network or via VPN, so students without VPN use https://lunduniversity.github.io/pgk/muntabot/
# instead. The compendium links (Compendium.base) point at the Pages copy of compendium.pdf, which
# introprog's publish.sh keeps in step with the headings table this build was made from.
# This assumes a clone of github.com/lunduniversity/lunduniversity.github.io at WEB_LOCAL_GITHUB.
WEB_LOCAL_GITHUB=../../lunduniversity/lunduniversity.github.io
WEB_DEST=pgk/muntabot
# Pull BEFORE copying: commits pushed from elsewhere would otherwise make the push below fail with
# "rejected (fetch first)". --ff-only never merges or rewrites; if the clone has diverged it stops,
# and the GitHub Pages update is skipped with a message. The if-test keeps set -e from aborting.
if (cd "$WEB_LOCAL_GITHUB" && git pull --ff-only)
then
  cp public/* "$WEB_LOCAL_GITHUB/$WEB_DEST/."
  # git diff --cached --quiet is true when nothing changed: then skip the commit, because a
  # failing git commit would abort this script under set -e.
  (cd "$WEB_LOCAL_GITHUB" && git add "$WEB_DEST" && { git diff --cached --quiet || { git commit -m "update pgk/muntabot" && git push; }; })
else
  echo "!!! could not fast-forward $WEB_LOCAL_GITHUB: SKIPPING the GitHub Pages update" >&2
fi
