package dev.opendrivedj.dj;

import dev.opendrivedj.lyrics.LrclibLyrics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-JVM internal DJ queue storing up to 5 upcoming candidates and bounded play history.
 * Filters out shorts, teasers, trailers, and duplicate videoIds/titles.
 * Prefers single tracks over compilation/medley uploads unless the user explicitly asks for one.
 * Also acts as fallback source when a player (e.g. Brave) does not expose ACTION_SKIP_TO_NEXT.
 */
public final class DjQueue {
    public static final int DEFAULT_MAX_UPCOMING = 5;
    private static final int MAX_HISTORY = 20;
    private static final Pattern NOISE_ITEM_RE = Pattern.compile(
            "(?i)(?:#shorts?\\b|\\bshorts\\b|\\bteaser\\b|\\btrailer\\b|\\bpreview\\b|티저|예고편?|쇼츠|하이라이트\\s*메들리\\s*티저)");
    private static final Pattern COMPILATION_QUERY_RE = Pattern.compile(
            "(?i)(?:모음집?|플레이\\s*리스트|playlist|메들리|medley|연속\\s*듣기|전곡|논스톱|non\\s*stop|"
                    + "킬링\\s*보이스|killing\\s*voice|베스트\\s*곡|(?:^|\\D)(?:[2-9]|[1-9]\\d+)\\s*곡(?![가-힣])|"
                    + "(?:^|\\D)\\d+\\s*(?:시간|hours?|hrs?)(?![가-힣A-Za-z]))");

    public static final class Item {
        public final String videoId;
        public final String title;
        public final String channelTitle;
        public final String watchUrl;

        public Item(String videoId, String title, String channelTitle) {
            this.videoId = videoId == null ? "" : videoId.trim();
            this.title = title == null ? "" : title.trim();
            this.channelTitle = channelTitle == null ? "" : channelTitle.trim();
            this.watchUrl = YouTubeZeroKeyResolver.buildWatchUrl(this.videoId).isEmpty()
                    ? ("https://www.youtube.com/watch?v=" + this.videoId + "&autoplay=1")
                    : YouTubeZeroKeyResolver.buildWatchUrl(this.videoId);
        }
    }

    private static final DjQueue SHARED = new DjQueue(DEFAULT_MAX_UPCOMING);

    private final int maxUpcoming;
    private final Deque<Item> upcoming = new ArrayDeque<>();
    private final Deque<Item> history = new ArrayDeque<>();
    private Item current;

    public DjQueue() {
        this(DEFAULT_MAX_UPCOMING);
    }

    public DjQueue(int maxUpcoming) {
        this.maxUpcoming = Math.max(1, maxUpcoming);
    }

    public static DjQueue shared() {
        return SHARED;
    }

    public static boolean isFilteredOut(String title) {
        if (title == null || title.trim().isEmpty()) {
            return true;
        }
        return NOISE_ITEM_RE.matcher(title).find();
    }

    /** Returns true when the user query explicitly asks for a compilation, playlist, medley, or multi-song upload. */
    public static boolean isCompilationRequested(String query) {
        if (query == null || query.trim().isEmpty()) {
            return false;
        }
        return COMPILATION_QUERY_RE.matcher(query).find();
    }

    /** Returns true when the video title looks like a compilation, medley, or multi-song upload. */
    public static boolean isCompilationItem(String title) {
        return LrclibLyrics.isMultiSongTitle(title);
    }

    private static String normalizeTitleKey(String title) {
        if (title == null) return "";
        return title.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9가-힣]+", " ")
                .trim();
    }

    public synchronized int replaceWithFiltered(List<Item> candidates) {
        return replaceWithFiltered(candidates, true);
    }

    public synchronized int replaceWithFiltered(List<Item> candidates, String query) {
        return replaceWithFiltered(candidates, !isCompilationRequested(query));
    }

    public synchronized int replaceWithFiltered(List<Item> candidates, boolean preferSingles) {
        upcoming.clear();
        return enqueueFiltered(candidates, preferSingles);
    }

    public synchronized int enqueueFiltered(List<Item> candidates) {
        return enqueueFiltered(candidates, true);
    }

    public synchronized int enqueueFiltered(List<Item> candidates, String query) {
        return enqueueFiltered(candidates, !isCompilationRequested(query));
    }

    public synchronized int enqueueFiltered(List<Item> candidates, boolean preferSingles) {
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        Set<String> seenIds = new HashSet<>();
        Set<String> seenTitles = new HashSet<>();
        if (current != null) {
            seenIds.add(current.videoId);
            seenTitles.add(normalizeTitleKey(current.title));
        }
        for (Item it : upcoming) {
            seenIds.add(it.videoId);
            seenTitles.add(normalizeTitleKey(it.title));
        }
        List<Item> deferredCompilations = preferSingles ? new ArrayList<>() : null;
        int added = 0;
        for (Item it : candidates) {
            if (upcoming.size() >= maxUpcoming) {
                break;
            }
            if (it == null || it.videoId.length() != 11) {
                continue;
            }
            if (isFilteredOut(it.title)) {
                continue;
            }
            if (preferSingles && isCompilationItem(it.title)) {
                deferredCompilations.add(it);
                continue;
            }
            String tKey = normalizeTitleKey(it.title);
            if (!seenIds.add(it.videoId)) {
                continue;
            }
            if (!tKey.isEmpty() && !seenTitles.add(tKey)) {
                continue;
            }
            upcoming.addLast(it);
            added++;
        }
        if (deferredCompilations != null && !deferredCompilations.isEmpty()) {
            for (Item it : deferredCompilations) {
                if (upcoming.size() >= maxUpcoming) {
                    break;
                }
                String tKey = normalizeTitleKey(it.title);
                if (!seenIds.add(it.videoId)) {
                    continue;
                }
                if (!tKey.isEmpty() && !seenTitles.add(tKey)) {
                    continue;
                }
                upcoming.addLast(it);
                added++;
            }
        }
        return added;
    }

    public synchronized int enqueueRadioMix(List<Item> candidates, String seedVideoId) {
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        Set<String> seenIds = new HashSet<>();
        Set<String> seenTitles = new HashSet<>();
        String seed = seedVideoId == null ? "" : seedVideoId.trim();
        if (!seed.isEmpty()) {
            seenIds.add(seed);
        }
        if (current != null) {
            seenIds.add(current.videoId);
            String tk = normalizeTitleKey(current.title);
            if (!tk.isEmpty()) seenTitles.add(tk);
        }
        for (Item it : history) {
            seenIds.add(it.videoId);
            String tk = normalizeTitleKey(it.title);
            if (!tk.isEmpty()) seenTitles.add(tk);
        }
        for (Item it : upcoming) {
            seenIds.add(it.videoId);
            String tk = normalizeTitleKey(it.title);
            if (!tk.isEmpty()) seenTitles.add(tk);
        }
        List<Item> deferredCompilations = new ArrayList<>();
        int added = 0;
        for (Item it : candidates) {
            if (upcoming.size() >= maxUpcoming) {
                break;
            }
            if (it == null || it.videoId.length() != 11 || isFilteredOut(it.title)) {
                continue;
            }
            if (isCompilationItem(it.title)) {
                deferredCompilations.add(it);
                continue;
            }
            String tKey = normalizeTitleKey(it.title);
            if (!seenIds.add(it.videoId)) {
                continue;
            }
            if (!tKey.isEmpty() && !seenTitles.add(tKey)) {
                continue;
            }
            upcoming.addLast(it);
            added++;
        }
        for (Item it : deferredCompilations) {
            if (upcoming.size() >= maxUpcoming) {
                break;
            }
            String tKey = normalizeTitleKey(it.title);
            if (!seenIds.add(it.videoId)) {
                continue;
            }
            if (!tKey.isEmpty() && !seenTitles.add(tKey)) {
                continue;
            }
            upcoming.addLast(it);
            added++;
        }
        return added;
    }

    public synchronized Item next() {
        if (upcoming.isEmpty()) {
            return null;
        }
        if (current != null) {
            history.addLast(current);
            while (history.size() > MAX_HISTORY) {
                history.removeFirst();
            }
        }
        current = upcoming.removeFirst();
        return current;
    }

    public synchronized Item previous() {
        if (history.isEmpty()) {
            return null;
        }
        if (current != null) {
            upcoming.addFirst(current);
            while (upcoming.size() > maxUpcoming) {
                upcoming.removeLast();
            }
        }
        current = history.removeLast();
        return current;
    }

    public synchronized Item peek() {
        return upcoming.peekFirst();
    }

    public synchronized Item getCurrent() {
        return current;
    }

    public synchronized void markPlayed(Item item) {
        if (item == null || item.videoId.length() != 11) return;
        if (current != null && !current.videoId.equals(item.videoId)) {
            history.addLast(current);
            while (history.size() > MAX_HISTORY) {
                history.removeFirst();
            }
        }
        current = item;
    }

    public synchronized int size() {
        return upcoming.size();
    }

    public synchronized int historySize() {
        return history.size();
    }

    public synchronized boolean hasNext() {
        return !upcoming.isEmpty();
    }

    public synchronized List<Item> snapshot() {
        return new ArrayList<>(upcoming);
    }

    public synchronized void clearUpcoming() {
        upcoming.clear();
    }

    public synchronized void clear() {
        upcoming.clear();
        history.clear();
        current = null;
    }
}
