#!/usr/bin/env bash
# One command that decides whether the Android app matches the mock and still builds.
#   1 unit tests            2 Roborazzi render + mock comparison (element-level is the gate)
#   3 lint                  4 assembleDebug
#   5 install + launch on the running emulator, screenshots of the sign-in screen and of the Kütüphane tab (reached with "Hesapsız devam et") in light and dark
# CHECK_PART=build runs steps 1-4 only, CHECK_PART=emulator step 5 only (with the APK of an earlier build), so the
# emulator never runs beside a Gradle build on a loaded machine; Gradle uses GRADLE_WORKERS workers (default 2).
# Everything lands in android/build/check/ (gitignored). Exit code 0 only if every step passed.
set -u
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$(echo ~/.local/share/jdks/jdk-21*)}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export PATH="$PATH:$ANDROID_HOME/platform-tools"
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
OUT="$PWD/build/check"
PKG=com.muratkirazkaya.meiro
mkdir -p "$OUT"
PART="${CHECK_PART:-all}"
[ "$PART" != emulator ] && rm -f "$OUT"/*.log "$OUT"/status.txt
rm -f "$OUT"/emulator-*.png
[ "$PART" != emulator ] && rm -rf "$OUT/empty" "$OUT/home" "$OUT/album" "$OUT/album-loading" "$OUT/album-offline" "$OUT/downloads-empty" "$OUT/library-ytm-loading" "$OUT/artist" "$OUT/mix" "$OUT/np" "$OUT/np-prep" "$OUT/upnext" "$OUT/lyrics" "$OUT/related" "$OUT/menu" "$OUT/addto" "$OUT/dellist" "$OUT/link" "$OUT/downloads" "$OUT/offline" "$OUT/history" "$OUT/stats" "$OUT/settings" "$OUT/account" "$OUT/histmenu" "$OUT/clearhist" "$OUT/loading" "$OUT/error" "$OUT/playerr" "$OUT/signin" "$OUT/ytmlogin" "$OUT/library" "$OUT/library-ytm" "$OUT/playlist" "$OUT/plsearch" "$OUT/plsort" "$OUT/search" "$OUT/search-done" "$OUT/search-suggest" "$OUT/search-loading" "$OUT/search-empty" "$OUT/search-library" "$OUT/pledit" "$OUT/releases" "$OUT/mixmenu" "$OUT/libsort" "$OUT/downloads-failed" "$OUT/home-mixes" "$OUT/home-mixes-building" "$OUT/mix-server" "$OUT/home-lists" "$OUT/home-lists-building" "$OUT/mix-daylist" "$OUT/stress" "$OUT/roborazzi"
declare -a RESULTS=()
FAILED=0
step() { # name, status, detail
  RESULTS+=("$2  $1${3:+  ($3)}")
  [ "$2" = FAIL ] && FAILED=1
}
gw() { ./gradlew --max-workers="${GRADLE_WORKERS:-2}" "$@" -q 2>&1 | grep -v "SDK XML\|^w: "; return "${PIPESTATUS[0]}"; }

if [ "$PART" != emulator ]; then
echo "== 1/5 unit tests"
# M2a: the sync engine's tests (JVM, MockWebServer, Room under Robolectric) are part of this step. The live tests
# (tools/live-sync.sh) are excluded here: MEIRO_LIVE_URL must be unset or Gradle would run only those.
unset MEIRO_LIVE_URL
if gw :app:cleanTestDebugUnitTest :app:testDebugUnitTest --tests 'com.muratkirazkaya.meiro.YtdlpTest' --tests 'com.muratkirazkaya.meiro.sync.*' --tests 'com.muratkirazkaya.meiro.data.*' --tests 'com.muratkirazkaya.meiro.playback.*' --tests 'com.muratkirazkaya.meiro.ui.ListMappingTest' --tests 'com.muratkirazkaya.meiro.ui.HomeMappingTest' --tests 'com.muratkirazkaya.meiro.ui.BrowseMappingTest' --tests 'com.muratkirazkaya.meiro.ui.MixMappingTest' --tests 'com.muratkirazkaya.meiro.ui.NowPlayingMappingTest' --tests 'com.muratkirazkaya.meiro.ui.TrackTabsMappingTest' --tests 'com.muratkirazkaya.meiro.ui.TrackMenuMappingTest' --tests 'com.muratkirazkaya.meiro.lyrics.*' --tests 'com.muratkirazkaya.meiro.recommend.*' --tests 'com.muratkirazkaya.meiro.youtube.*' --tests 'com.muratkirazkaya.meiro.search.*' --tests 'com.muratkirazkaya.meiro.musicbrainz.*' --tests 'com.muratkirazkaya.meiro.downloads.*' --tests 'com.muratkirazkaya.meiro.ui.DownloadsMappingTest' --tests 'com.muratkirazkaya.meiro.ui.M6bMappingTest' --tests 'com.muratkirazkaya.meiro.ui.M6cMappingTest' --tests 'com.muratkirazkaya.meiro.ui.M6dMappingTest' --tests 'com.muratkirazkaya.meiro.ui.M6fMappingTest' --tests 'com.muratkirazkaya.meiro.ui.M6gMappingTest' --tests 'com.muratkirazkaya.meiro.ui.M6hMappingTest' --tests 'com.muratkirazkaya.meiro.ui.MotionTest' --tests 'com.muratkirazkaya.meiro.ui.GestureTest' --tests 'com.muratkirazkaya.meiro.ui.SnackTest' --tests 'com.muratkirazkaya.meiro.ui.W1Test' --tests 'com.muratkirazkaya.meiro.ui.W2Test' --tests 'com.muratkirazkaya.meiro.ui.W3MappingTest' --tests 'com.muratkirazkaya.meiro.ui.W3ScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W4MappingTest' --tests 'com.muratkirazkaya.meiro.ui.W4ScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W5MappingTest' --tests 'com.muratkirazkaya.meiro.ui.W5ScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W5BarsTest' --tests 'com.muratkirazkaya.meiro.ui.W6MappingTest' --tests 'com.muratkirazkaya.meiro.ui.W6ScreenTest' --tests 'com.muratkirazkaya.meiro.links.*' --tests 'com.muratkirazkaya.meiro.ui.W7ScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W7IntentTest' --tests 'com.muratkirazkaya.meiro.ui.W7ListTitleTest' --tests 'com.muratkirazkaya.meiro.ui.W8MappingTest' --tests 'com.muratkirazkaya.meiro.ui.W8ScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W8bScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W9ScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W9Test' --tests 'com.muratkirazkaya.meiro.sync.ListPushTest' --tests 'com.muratkirazkaya.meiro.recommend.W8DislikeTest' --tests 'com.muratkirazkaya.meiro.playback.W8LoudnessTest' --tests 'com.muratkirazkaya.meiro.downloads.W8DownloadsTest' --tests 'com.muratkirazkaya.meiro.ui.ServerMixMappingTest' --tests 'com.muratkirazkaya.meiro.ui.ServerMixShelfTest' --tests 'com.muratkirazkaya.meiro.ui.ServerListMappingTest' --tests 'com.muratkirazkaya.meiro.ui.ServerListShelfTest' >"$OUT/unit.log"; then
  step "unit tests (YtdlpTest + sync/data/playback engine tests + home mapping (greeting, minutes today, Daily mix, quick picks, recent plays) + YouTube Music search and browse (album, artist) parsers and album/artist mapping against recorded responses, SoundCloud parse, provider merge, search controller, Daily mix page mapping, taste profile + ranking (ported Go tests and a golden run of the Go code), Daily mix gathering against recorded related pages, writing the shared Daily mix, auto-play's up-next parser against recorded pages and its fill rules, full player and up-next mapping, lyrics (YouTube Music lyrics parser against recorded pages, LRCLIB reader and client, the lookup order, per-track loads) and related tab mapping, track menu / add-to / list menu mapping (list items, artist and album lookup against a recorded search), MusicBrainz client (desktop User-Agent, 1 s queue, cooldown, cache) and link rules (certain match, ranking, auto-link) against recorded answers, downloads (store and removals, sync snapshot, ranged and HLS fetch against a local server, playback cache with LRU eviction and clearing, the 2-at-a-time queue, stop, failures, Wi-Fi only) and the downloads mapping, history (days, totals, notes, filters, search), stats (local fold, server summary, bars) and account lines, M6c: play errors in Turkish, the skip snack, the search's YouTube Music error with Tekrar dene and its retries by itself, the player's error lines, the lock screen's metadata, M6d: the search's MusicBrainz artists (search, popularity order, fallback to YouTube Music's artists, chips) and the MusicBrainz artist page (top recordings, 12 links paced, playable link rules, lookup, similar artists, the page mapping) against recorded answers, M6e: the download service start and stop rules against the real queue (finished, all failed, Hepsini durdur, waiting for Wi-Fi, a new queue, a refused start) and the download notification text, M6f: the YouTube Music session (SAPISIDHASH, cookie parse and redaction, the https youtube.com guard, signed-in and anonymous request headers, the account menu parser on synthetic answers, sign-in kept only for the current page, restore, the minute check, expiry, sign-out, a check on its way after sign-out, the page wait on a virtual clock, no secret or name in the log) and the settings line, M6g: the YouTube Music library (landing page and its continuation, each list once, the liked songs apart, saved albums), the liked songs to their last page, the new releases, the session on every request and none without it, the feed following the session (signed out asks nothing, a sign-out drops, a failed read keeps the last), and the mapping to the mock (the tab rows, the liked tile second, the shelf tiles, the list on the playlist screen), M6h: liking on YouTube Music (the like and unlike writes with the session, a refusal in the body taken back, one write at a time, the status from next, learned once per session and forgotten at sign-out, nothing signed out), the playlist page's search and order, the swatches' colours against the desktop's m3 output, the share links, gestures: the mock's numbers, the axis decision, the nested scroll rule, a sheet pulled down and let go, the tab swipe, the row swipe to play next, the full player pulled down and the mini player swiped up, W4: the 350 dp/s flick and the one release rule (a flick decides by its direction, a slower let go by distance) against the mock's GEST, the tab axis lock at 2 to 1, the row swipe's resistance and glyph progress, haptics once per crossing (row 40%, player pull 35%, mini and cover skip, queue pick-up and slots, seek grab, heart, tab commit), the pressed overlay and the 96% play press drawn, long press opening a row's menu with one tick, the settle from the finger's speed, mini player and cover swipe to skip and spring back, the mini player sliding in and out, the pill, the player's background keeping the old colours until the new are read, W5: list keys with occurrence counts, the queue's 48dp handle, rows making room, lift, auto-scroll and the held row kept under the finger, swipe left and the menu taking a track out of the queue with Geri al putting it back at its place, removal and undo gliding, what recomposes for the player's clock (counted before and after), the lists read from an immutable snapshot during a write, pages mapped off the main thread with the playing row marked afterwards, searches debounced, the equaliser and the mini bar without recomposition, the player kept composed off the screen, status and navigation bar icons switching at half open, the saved theme applied before the window, W6: the page errors in Turkish (no network is Bağlantı yok, never the exception text), the hero seeds of pages opened from a tile, the saved places of Kaldığın yerden and the plan that picks a track up there in its list, the saved menus, the up-next reasons in the mix page's Turkish, a YouTube Music list read as its first page and then each next page appended, a tap on the open tab scrolling it to the top and the tabs keeping their place, Ara focusing and selecting its field, the page title fading into the top bar, pull to refresh, the album's artist line, the first frame of every page built off the main thread, the loading and offline album, the empty downloads and the loading YouTube Music tab against the mock, W7: the search's loading row until YouTube Music answers and its empty state once everyone has, YouTube Music suggestions asked once after a 250 ms pause, a filter chip searching the text that was typed, Tümü opening its chip only when Hepsi cut something off, Kütüphanende finding own lists and tracks without case or accents, SoundCloud held until YouTube Music has answered and then only appended (no shown row moves), the keyboard going after a recent search, a suggestion, a result or a drag (not a programmatic scroll), which addresses Meiro opens (watch pages, youtu.be, music.youtube.com pages, SoundCloud tracks and sets; no other youtube.com page) and the unknown ones as a snack request, shared text with a link, a list page without a title of its own naming itself from the row that opened it or its tracks album, SoundCloud rows staying while Tekrar dene asks YouTube Music again, the notifications starting the player and İndirilenler through two different PendingIntents, undo: the snack with Geri al (4 s, 2.6 s, restart on the same message, 48dp button), queue add and clear taken back, a list track put back in its place, a download removal that waits for the snack, W9 accessibility: icon buttons with a Turkish description and role and states, the mini player and the full player root, seek bar and slider that can be set, queue and edit rows with move and remove actions, switch rows as one switch, and an audit of every main screen (Home, Ara, Kütüphane, İndirilenler, playlist, album, artist, player, queue, lyrics, related, menus, link, account, settings) that fails on a clickable without a label, an icon only button without a role, a touch area under 48dp or a progress bar that cannot be set, server Daily Mixes: the mix client against a local server (the day, leases of two, answers gzipped as they came, a failure as an error), the worker (two at a time, the pause before each page, polling when no task is free, a refused answer goes on, three failed pages in a row stop it in Turkish until the retry time, the server out of reach, its own failure, an ended session, one run at a time, none while hidden, a new day), the raw YouTube Music pages through the parsers own requests, the lists the server made through the sync (maker, line, reasons, never sent back, kept on a first read), the database upgrade, the Home shelf and the mix page mapping, kept out of the own lists, add-to, search and taste, no own Daily mix written with an account, the server's Daylist, Haftalık Keşif and Yeni Çıkanlar Radarı: the time zone and the lease's kinds, the lists in the answer, the releases and album tasks (the artist's and the album's page), the run going on while any list is made and reading them again after each batch, asking again after 30 minutes for the next time of day, an older server without lists, the IANA zone name, the lists through the sync and never sent back, the Senin için shelf (ready, being made with each list's numbers, the period before while waiting, why a run stopped, no card no shelf), the Daily Mix shelf without them, each list's page note, kept out of the own lists, add-to, search and taste)" PASS
else tail -20 "$OUT/unit.log"; step "unit tests" FAIL "see $OUT/unit.log"; fi

echo "== 2/5 Roborazzi render + mock comparison"
./gradlew --max-workers="${GRADLE_WORKERS:-2}" :app:cleanTestDebugUnitTest :app:testDebugUnitTest --tests 'com.muratkirazkaya.meiro.ui.EmptyScreenTest' --tests 'com.muratkirazkaya.meiro.ui.SignInScreenTest' --tests 'com.muratkirazkaya.meiro.ui.LibraryScreenTest' --tests 'com.muratkirazkaya.meiro.ui.PlaylistScreenTest' --tests 'com.muratkirazkaya.meiro.ui.PlaylistScrolledTest' --tests 'com.muratkirazkaya.meiro.ui.SearchScreenTest' --tests 'com.muratkirazkaya.meiro.ui.SearchDoneScreenTest' --tests 'com.muratkirazkaya.meiro.ui.SearchDoneScrolledTest' --tests 'com.muratkirazkaya.meiro.ui.StressTest' --tests 'com.muratkirazkaya.meiro.ui.SearchStressTest' --tests 'com.muratkirazkaya.meiro.ui.HomeScreenTest' --tests 'com.muratkirazkaya.meiro.ui.HomeScrolledTest' --tests 'com.muratkirazkaya.meiro.ui.HomeStressTest' --tests 'com.muratkirazkaya.meiro.ui.CoverRealDataTest' --tests 'com.muratkirazkaya.meiro.ui.AlbumScreenTest' --tests 'com.muratkirazkaya.meiro.ui.ArtistScreenTest' --tests 'com.muratkirazkaya.meiro.ui.ArtistScrolledTest' --tests 'com.muratkirazkaya.meiro.ui.DetailStressTest' --tests 'com.muratkirazkaya.meiro.ui.MixScreenTest' --tests 'com.muratkirazkaya.meiro.ui.MixScrolledTest' --tests 'com.muratkirazkaya.meiro.ui.MixStressTest' --tests 'com.muratkirazkaya.meiro.ui.NowPlayingScreenTest' --tests 'com.muratkirazkaya.meiro.ui.UpNextScreenTest' --tests 'com.muratkirazkaya.meiro.ui.NowPlayingStressTest' --tests 'com.muratkirazkaya.meiro.ui.TrackTabsScreenTest' --tests 'com.muratkirazkaya.meiro.ui.TrackTabsStressTest' --tests 'com.muratkirazkaya.meiro.ui.MenuScreenTest' --tests 'com.muratkirazkaya.meiro.ui.MenuStressTest' --tests 'com.muratkirazkaya.meiro.ui.LinkScreenTest' --tests 'com.muratkirazkaya.meiro.ui.LinkStressTest' --tests 'com.muratkirazkaya.meiro.ui.DownloadsScreenTest' --tests 'com.muratkirazkaya.meiro.ui.DownloadsStressTest' --tests 'com.muratkirazkaya.meiro.ui.M6bScreenTest' --tests 'com.muratkirazkaya.meiro.ui.M6bStressTest' --tests 'com.muratkirazkaya.meiro.ui.M6cScreenTest' --tests 'com.muratkirazkaya.meiro.ui.M6cStressTest' --tests 'com.muratkirazkaya.meiro.ui.M6dScreenTest' --tests 'com.muratkirazkaya.meiro.ui.M6dStressTest' --tests 'com.muratkirazkaya.meiro.ui.M6fScreenTest' --tests 'com.muratkirazkaya.meiro.ui.M6fStressTest' --tests 'com.muratkirazkaya.meiro.ui.M6gScreenTest' --tests 'com.muratkirazkaya.meiro.ui.M6gStressTest' --tests 'com.muratkirazkaya.meiro.ui.M6hScreenTest' --tests 'com.muratkirazkaya.meiro.ui.M6hStressTest' --tests 'com.muratkirazkaya.meiro.ui.W6ScreenTest' --tests 'com.muratkirazkaya.meiro.ui.SearchStatesScreenTest' --tests 'com.muratkirazkaya.meiro.ui.PleditScreenTest' --tests 'com.muratkirazkaya.meiro.ui.ReleasesScreenTest' --tests 'com.muratkirazkaya.meiro.ui.MixMenuScreenTest' --tests 'com.muratkirazkaya.meiro.ui.LibSortScreenTest' --tests 'com.muratkirazkaya.meiro.ui.DownloadsFailedScreenTest' --tests 'com.muratkirazkaya.meiro.ui.W9FontTest' --tests 'com.muratkirazkaya.meiro.ui.HomeMixesScreenTest' --tests 'com.muratkirazkaya.meiro.ui.HomeMixesBuildingScreenTest' --tests 'com.muratkirazkaya.meiro.ui.MixServerScreenTest' --tests 'com.muratkirazkaya.meiro.ui.HomeListsScreenTest' --tests 'com.muratkirazkaya.meiro.ui.HomeListsBuildingScreenTest' --tests 'com.muratkirazkaya.meiro.ui.MixDaylistScreenTest' -q >"$OUT/compare.log" 2>&1
CMP=$?
# playlist-scrolled: the same screen scrolled to its end, so the mock's offscreen elements are compared too.
# home-scrolled: home scrolled to its end ("Kaldığın yerden" and the "Yeni çıkanlar" shelf).
# search-done-scrolled: the same for the search results (the preview row, "Albümler" and "Listeler").
# artist-scrolled: the artist page scrolled to its shelves ("Albümler", "Benzer sanatçılar").
# mix-scrolled: the Daily mix page scrolled so all six rows and their reasons are on screen.
# history-scrolled, stats-scrolled, settings-scrolled1..3 (M6b): the same screens scrolled so every element of the mock is compared.
# M6d: artist (and artist-scrolled) now holds the mock's recording with no link to play (`naRow`); the MusicBrainz
# artist page and the search's MusicBrainz rows run in M6dScreenTest (controls) and M6dStressTest (structural rules).
# M6f: ytmlogin (Google's page inside the frame is marked web in mock-keys/ytmlogin.json: not compared, the frame is); settings-ytm: the
# settings screen with the YouTube Music row from the app's mapping of a fake signed-in session (summary-<theme>-ytm.txt).
# M6g: library-ytm (the Library's YouTube Music tab from the app's mapping of the mock's library; home already is the signed-in state).
# M6h: plsearch (the playlist's search bar open with "ka") and plsort (its order sheet).
# loading, error, playerr (M6c); lock is System UI (mock-keys/lock.json names each element's Android counterpart, checked on the emulator).
for screen in empty home home-scrolled signin library library-ytm library-ytm-loading downloads-empty album-loading album-offline playlist playlist-scrolled plsearch plsort search search-suggest search-loading search-empty search-library search-done search-done-scrolled album artist artist-scrolled artist-scrolled2 mix mix-scrolled np np-prep upnext lyrics related menu addto dellist link downloads offline history history-scrolled stats stats-scrolled settings settings-scrolled1 settings-scrolled2 settings-scrolled3 account histmenu clearhist loading error playerr ytmlogin settings-ytm pledit releases mixmenu libsort downloads-failed home-mixes home-mixes-building mix-server home-lists home-lists-building mix-daylist; do
  for t in light dark; do
    f="$OUT/$screen/summary-$t.txt"; [ "$screen" = playlist-scrolled ] && f="$OUT/playlist/summary-$t-scrolled.txt"
    [ "$screen" = search-done-scrolled ] && f="$OUT/search-done/summary-$t-scrolled.txt"
    [ "$screen" = home-scrolled ] && f="$OUT/home/summary-$t-scrolled.txt"
    [ "$screen" = artist-scrolled ] && f="$OUT/artist/summary-$t-scrolled.txt"
    [ "$screen" = artist-scrolled2 ] && f="$OUT/artist/summary-$t-scrolled2.txt"
    [ "$screen" = mix-scrolled ] && f="$OUT/mix/summary-$t-scrolled.txt"
    case "$screen" in history-scrolled|stats-scrolled|settings-scrolled*|settings-ytm) f="$OUT/${screen%%-*}/summary-$t-${screen#*-}.txt" ;; esac
    if [ -f "$f" ]; then
      echo "  [$screen]"; sed -n 1,2p "$f"
      n=$(sed -n '3,$p' "$f" | grep -c .)
      [ "$n" -gt 0 ] && { echo "  mismatches ($screen, $t):"; sed -n '3,$p' "$f" | grep . | sed 's/^/    - /'; }
    else echo "  no summary for $screen $t"; CMP=1; fi
  done
done
if [ $CMP -eq 0 ]; then step "mock comparison (element-level, empty + home + signin + library + library-ytm + playlist + plsearch + plsort + search + search-done + album + artist + mix + np + np-prep + upnext + lyrics + related + menu + addto + dellist + link + downloads + offline + history + stats + settings + account + histmenu + clearhist + loading + error + playerr + ytmlogin + settings with the signed-in YouTube Music row + album-loading + album-offline + downloads-empty + library-ytm-loading + search-suggest + search-loading + search-empty + search-library + artist scrolled to its end + pledit + releases + mixmenu + libsort + downloads-failed + home-mixes + home-mixes-building + mix-server + home-lists + home-lists-building + mix-daylist, light+dark) and stress renders (long names, 320dp, font 1.3), real-data cover rules (no letterbox band, mini player cover and source icons), M6d MusicBrainz artist page and search rows (controls, stress), M6f sign-in screen and YouTube Music row (controls, stress), M6g YouTube Music tab, Home signed in and out, a YouTube Music list on the playlist screen (controls, stress), M6h playlist search and order sheet, hearts, search list rows, album share, swatches (controls, stress), W9 font scale 2.0 on every main screen in both themes (no text cut off, the stress rules)" PASS "side-by-side: $OUT/{empty,home,signin,library,library-ytm,playlist,plsearch,plsort,search,search-done,album,artist,mix,np,np-prep,upnext,lyrics,related,menu,addto,dellist,link,downloads,offline,history,stats,settings,account,histmenu,clearhist,loading,error,playerr,ytmlogin}/side-by-side-{light,dark}.png, stress: $OUT/stress/"
else step "mock comparison (element-level)" FAIL "see above, $OUT/compare.log"; fi

echo "== 3/5 lint"
if gw :app:lintDebug >"$OUT/lint.log"; then step "lint (lintDebug)" PASS
else tail -20 "$OUT/lint.log"; step "lint" FAIL "see $OUT/lint.log and app/build/reports/lint-results-debug.html"; fi

echo "== 4/5 assembleDebug"
if gw :app:assembleDebug >"$OUT/assemble.log"; then step "assembleDebug" PASS
else tail -20 "$OUT/assemble.log"; step "assembleDebug" FAIL "see $OUT/assemble.log"; fi

fi

if [ "$PART" != build ]; then
echo "== 5/5 emulator"
APK=app/build/outputs/apk/debug/app-debug.apk
shot() { adb exec-out screencap -p >"$OUT/emulator-$1.png"; }
if ! adb get-state >/dev/null 2>&1; then step "emulator screenshots" FAIL "no device $ANDROID_SERIAL"
elif [ ! -f "$APK" ]; then step "emulator screenshots" FAIL "no APK"
else
  ORIG_NIGHT=$(adb shell cmd uimode night | grep -o 'yes\|no\|auto' | head -1)
  if adb install -r "$APK" >"$OUT/install.log" 2>&1 && adb shell am force-stop $PKG &&
     adb shell am start -W -n $PKG/.MainActivity >"$OUT/launch.log" 2>&1; then
    ok=1
    for mode in no yes; do
      theme=light; [ $mode = yes ] && theme=dark
      adb shell cmd uimode night $mode >/dev/null; sleep 2
      adb shell pm clear $PKG >/dev/null; adb shell am start -W -n $PKG/.MainActivity >/dev/null 2>&1; sleep 3
      # sign-in screen first (fresh data: no account), then "Hesapsız devam et" opens the shell
      shot signin-$theme; echo "  screenshot signin-$theme: $OUT/emulator-signin-$theme.png"
      for label in "Hesapsız devam et" "Kütüphane"; do
        adb shell uiautomator dump /sdcard/meiro-ui.xml >/dev/null 2>&1
        adb pull /sdcard/meiro-ui.xml "$OUT/emulator-ui-$theme.xml" >/dev/null 2>&1
        xy=$(python3 - "$OUT/emulator-ui-$theme.xml" "$label" <<'PY'
import re,sys
s=open(sys.argv[1],encoding='utf-8').read()
best=None
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s):
    if m.group(1)==sys.argv[2]:
        x0,y0,x1,y1=map(int,m.groups()[1:]); best=((x0+x1)//2,(y0+y1)//2)
if best: print(best[0],best[1])
PY
)
        if [ -z "$xy" ]; then ok=0; echo "  could not find \"$label\" in the UI tree ($theme)"; break; fi
        adb shell input tap $xy; sleep 2
      done
      shot $theme; echo "  screenshot $theme: $OUT/emulator-$theme.png"
    done
    [ "$ORIG_NIGHT" = yes ] && adb shell cmd uimode night yes >/dev/null || adb shell cmd uimode night no >/dev/null
    if [ $ok -eq 1 ]; then step "install + launch + screenshots" PASS "$OUT/emulator-{signin-,}{light,dark}.png"
    else step "install + launch + screenshots" FAIL; fi
  else tail -5 "$OUT/install.log" "$OUT/launch.log"; step "install/launch" FAIL; fi
fi
fi

echo
echo "================ SUMMARY ================"
printf '%s\n' "${RESULTS[@]}" | tee "$OUT/status.txt"
if [ $FAILED -eq 0 ]; then echo "PASS"; echo PASS >>"$OUT/status.txt"; exit 0
else echo "FAIL"; echo FAIL >>"$OUT/status.txt"; exit 1; fi
