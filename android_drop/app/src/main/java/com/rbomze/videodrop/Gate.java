package com.rbomze.videodrop;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Who may get in. Plain Java (no Android classes), so it can be tested on a PC.
 *
 * Connections: at most MAX_OPEN at a time and MAX_OPEN_PER_IP from one address (so that one device cannot take
 * every place); each is served by a thread of its own.
 *
 * Wrong passwords: MAX_FAILS within WINDOW_MS block that address for BLOCK_MS. Looking whether an address is
 * blocked, comparing the password and counting a failure happen in ONE locked step: otherwise somebody could open
 * many connections first and then try a different password on each of them.
 */
final class Gate {
    static final int MAX_FAILS = 3;
    static final long WINDOW_MS = 60_000, BLOCK_MS = 240_000;
    static final int MAX_OPEN = 24, MAX_OPEN_PER_IP = 8;

    private final Map<String, Integer> open = new HashMap<>();
    private int openTotal;

    enum Auth { OK, WRONG, WRONG_NOW_BLOCKED, BLOCKED }

    private final Map<String, ArrayDeque<Long>> fails = new HashMap<>();
    private final Map<String, Long> blockedUntil = new HashMap<>();

    /** Takes a place for a new connection; false when there is none. Every true must be followed by one leave(). */
    synchronized boolean enter(String ip) {
        int mine = open.containsKey(ip) ? open.get(ip) : 0;
        if (openTotal >= MAX_OPEN || mine >= MAX_OPEN_PER_IP) return false;
        open.put(ip, mine + 1);
        openTotal++;
        return true;
    }

    synchronized void leave(String ip) {
        Integer mine = open.get(ip);
        if (mine == null) return;
        if (mine <= 1) open.remove(ip); else open.put(ip, mine - 1);
        openTotal--;
    }

    synchronized boolean isBlocked(String ip, long now) {
        Long until = blockedUntil.get(ip);
        if (until == null) return false;
        if (now < until) return true;
        blockedUntil.remove(ip);
        return false;
    }

    /** The only way to compare a password. BLOCKED: it was not even looked at (also when it would have been right). */
    synchronized Auth check(String ip, String expected, String given, long now) {
        if (isBlocked(ip, now)) return Auth.BLOCKED;
        if (given != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8))) return Auth.OK;
        ArrayDeque<Long> q = fails.get(ip);
        if (q == null) { q = new ArrayDeque<>(); fails.put(ip, q); }
        q.add(now);
        while (!q.isEmpty() && now - q.peekFirst() > WINDOW_MS) q.removeFirst();
        if (q.size() < MAX_FAILS) return Auth.WRONG;
        blockedUntil.put(ip, now + BLOCK_MS);
        fails.remove(ip);
        return Auth.WRONG_NOW_BLOCKED;
    }
}
