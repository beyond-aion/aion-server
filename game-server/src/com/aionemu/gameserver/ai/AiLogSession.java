package com.aionemu.gameserver.ai;

import java.util.Set;

import com.aionemu.gameserver.model.gameobjects.player.Player;

/**
 * The state of one AI debug session: who gets the lines in the chat, which kinds are shown, and the bookkeeping of the lines that repeat. The logic that
 * uses it lives in {@link AILogger}.
 */
public final class AiLogSession {

	private volatile Player admin;
	private volatile Set<AiLogCategory> categories;
	private final String npcLabel;

	/** Start of the time shown in the chat: the first FIGHT state, or the first line if no fight came. 0 before the first line. */
	private long originMs;
	private boolean fightClockStarted;

	/** The run of lines that repeat: the category, normalized text and time of the first and last line, and the lines suppressed since then. */
	private AiLogCategory runCategory;
	private String runKey;
	private String runText;
	private long runFirstMs;
	private long runLastMs;
	private int runSuppressed;

	public AiLogSession(Player admin, Set<AiLogCategory> categories, String npcLabel) {
		this.admin = admin;
		this.categories = categories;
		this.npcLabel = npcLabel;
	}

	public Player getAdmin() {
		return admin;
	}

	public void setAdmin(Player admin) {
		this.admin = admin;
	}

	public Set<AiLogCategory> getCategories() {
		return categories;
	}

	public void setCategories(Set<AiLogCategory> categories) {
		this.categories = categories;
	}

	public String getNpcLabel() {
		return npcLabel;
	}

	public long getOriginMs() {
		return originMs;
	}

	public void setOriginMs(long originMs) {
		this.originMs = originMs;
	}

	public boolean isFightClockStarted() {
		return fightClockStarted;
	}

	public void setFightClockStarted(boolean fightClockStarted) {
		this.fightClockStarted = fightClockStarted;
	}

	public AiLogCategory getRunCategory() {
		return runCategory;
	}

	public String getRunKey() {
		return runKey;
	}

	public String getRunText() {
		return runText;
	}

	public long getRunFirstMs() {
		return runFirstMs;
	}

	public long getRunLastMs() {
		return runLastMs;
	}

	public int getRunSuppressed() {
		return runSuppressed;
	}

	public void setRunCategory(AiLogCategory runCategory) {
		this.runCategory = runCategory;
	}

	public void setRunKey(String runKey) {
		this.runKey = runKey;
	}

	public void setRunText(String runText) {
		this.runText = runText;
	}

	public void setRunFirstMs(long runFirstMs) {
		this.runFirstMs = runFirstMs;
	}

	public void setRunLastMs(long runLastMs) {
		this.runLastMs = runLastMs;
	}

	public void setRunSuppressed(int runSuppressed) {
		this.runSuppressed = runSuppressed;
	}
}
