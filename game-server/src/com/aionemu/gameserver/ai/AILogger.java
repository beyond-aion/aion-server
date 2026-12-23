package com.aionemu.gameserver.ai;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * Writes the AI debug output of a logging NPC to the server log, and to the chat of the GM who turned the logging on. A line that repeats within
 * {@link #REPEAT_WINDOW_MS} is counted instead of written again; the count follows as a summary line before the next different line.
 *
 * @author ATracer
 */
public class AILogger {

	private static final Logger log = LoggerFactory.getLogger(AILogger.class);

	/** Milliseconds in which a line of the same kind and text counts as a repeat. */
	private static final long REPEAT_WINDOW_MS = 2000;
	/** Longest run of repeats before its summary is written, so a long repetition still shows progress. */
	private static final long REPEAT_RUN_MAX_MS = 10_000;
	private static final int NPC_LABEL_MAX_LENGTH = 24;
	private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*\\]");
	private static final Pattern NUMBERS = Pattern.compile("[-+]?\\d+(\\.\\d+)?");
	/** Frames of the AI core that are skipped when the cause of a change is looked up; the callers of the core are the cause. */
	private static final Set<String> AI_CORE_CLASSES = Set.of(AILogger.class.getName(), AbstractAI.class.getName(), NpcAI.class.getName());
	private static final Set<AiLogCategory> STANDARD_CATEGORIES = Collections
		.unmodifiableSet(EnumSet.copyOf(Arrays.stream(AiLogCategory.values()).filter(AiLogCategory::isStandard).toList()));

	/** Writes a line of the kind {@link AiLogCategory#EVENT}, shown only when all kinds are on. */
	public static void info(AbstractAI<? extends Creature> ai, String message) {
		emit(ai, AiLogCategory.EVENT, message);
	}

	/** Writes a line of the given kind. */
	public static void info(AbstractAI<? extends Creature> ai, AiLogCategory category, String message) {
		emit(ai, category, message);
	}

	/**
	 * Writes a state or substate change that has just happened. The cause is the first caller outside the AI core, so the line says what started the change.
	 */
	public static void transition(AbstractAI<? extends Creature> ai, AiLogCategory category, String change) {
		if (wants(ai, category))
			emit(ai, category, change + " (Grund: " + callerOutsideAiCore() + ")");
	}

	/** Writes a movement line, kind {@link AiLogCategory#MOVE}, or {@link AiLogCategory#PATH} for navigation results. Needs the server setting for movement. */
	public static void moveinfo(Creature owner, String message) {
		if (AIConfig.MOVE_DEBUG)
			emit(owner.getAi(), isPathMessage(message) ? AiLogCategory.PATH : AiLogCategory.MOVE, message);
	}

	/** Whether the NPC has movement or path lines on, so the caller may build a line for {@link #moveinfo}. */
	public static boolean isMoveLogging(Creature owner) {
		return AIConfig.MOVE_DEBUG && (wants(owner.getAi(), AiLogCategory.MOVE) || wants(owner.getAi(), AiLogCategory.PATH));
	}

	/** Starts the logging of the NPC for the given kinds, or changes the kinds and the GM of a running logging. */
	public static void enable(AbstractAI<? extends Creature> ai, Player admin, Set<AiLogCategory> categories) {
		AiLogSession session = ai.getLogSession();
		if (session == null) {
			ai.setLogSession(new AiLogSession(admin, Set.copyOf(categories), npcLabel(ai)));
		} else {
			session.setAdmin(admin);
			session.setCategories(Set.copyOf(categories));
		}
	}

	/** Adds kinds to the logging of the NPC; a logging that is not running starts with the standard kinds. */
	public static void addCategories(AbstractAI<? extends Creature> ai, Player admin, Set<AiLogCategory> extra) {
		Set<AiLogCategory> merged = EnumSet.noneOf(AiLogCategory.class);
		merged.addAll(activeCategories(ai));
		merged.addAll(extra);
		enable(ai, admin, merged);
	}

	public static void disable(AbstractAI<? extends Creature> ai) {
		ai.setLogSession(null);
	}

	/** The kinds that a plain "//ai log" shows. */
	public static Set<AiLogCategory> standardCategories() {
		return STANDARD_CATEGORIES;
	}

	/** The kinds the logging of the NPC shows now, or none when it is off. */
	public static Set<AiLogCategory> activeCategories(AbstractAI<? extends Creature> ai) {
		AiLogSession session = ai.getLogSession();
		return session == null ? Collections.emptySet() : session.getCategories();
	}

	/** Maps a word of the admin command to a kind; "flee" and "return" name {@link AiLogCategory#FLEE_RETURN}. Returns null for an unknown word. */
	public static AiLogCategory parseCategory(String word) {
		String name = word.toUpperCase(Locale.ROOT);
		if (name.equals("FLEE") || name.equals("RETURN"))
			return AiLogCategory.FLEE_RETURN;
		for (AiLogCategory category : AiLogCategory.values()) {
			if (category.name().equals(name))
				return category;
		}
		return null;
	}

	private static boolean wants(AbstractAI<?> ai, AiLogCategory category) {
		AiLogSession session = ai.getLogSession();
		return session != null && session.getCategories().contains(category);
	}

	private static void emit(AbstractAI<? extends Creature> ai, AiLogCategory category, String message) {
		AiLogSession session = ai.getLogSession();
		if (session == null || !session.getCategories().contains(category))
			return;
		synchronized (session) {
			long now = System.currentTimeMillis();
			String key = collapses(category) ? normalize(message) : null;
			boolean repeatsRun = key != null && key.equals(session.getRunKey()) && session.getRunCategory() == category
				&& now - session.getRunLastMs() <= REPEAT_WINDOW_MS && now - session.getRunFirstMs() < REPEAT_RUN_MAX_MS;
			if (repeatsRun) {
				countSuppressed(session, now);
				return;
			}
			writeRunSummary(ai, session);
			startRun(session, category, key, message, now);
			deliver(ai, session, category, message, now);
		}
	}

	/** Starts a new run of repeated lines with the given line as its first line. */
	private static void startRun(AiLogSession session, AiLogCategory category, String key, String text, long nowMs) {
		session.setRunCategory(category);
		session.setRunKey(key);
		session.setRunText(text);
		session.setRunFirstMs(nowMs);
		session.setRunLastMs(nowMs);
		session.setRunSuppressed(0);
	}

	/** Counts one more suppressed repeat of the running run and moves its last time to now. */
	private static void countSuppressed(AiLogSession session, long nowMs) {
		session.setRunLastMs(nowMs);
		session.setRunSuppressed(session.getRunSuppressed() + 1);
	}

	/** Ends the running run: no key is left to match, so the next line starts a new run. */
	private static void endRun(AiLogSession session) {
		session.setRunKey(null);
		session.setRunSuppressed(0);
	}

	/** The summary of a run of repeated lines, written before the next line that is not a repeat. */
	private static void writeRunSummary(AbstractAI<? extends Creature> ai, AiLogSession session) {
		if (session.getRunSuppressed() == 0)
			return;
		String summary = session.getRunText() + " (x" + (session.getRunSuppressed() + 1) + " in " + seconds(session.getRunLastMs() - session.getRunFirstMs())
			+ " s)";
		deliver(ai, session, session.getRunCategory(), summary, session.getRunLastMs());
		endRun(session);
	}

	private static void deliver(AbstractAI<? extends Creature> ai, AiLogSession session, AiLogCategory category, String message, long nowMs) {
		if (session.getOriginMs() == 0)
			session.setOriginMs(nowMs);
		if (!session.isFightClockStarted() && ai.getState() == AIState.FIGHT) {
			session.setFightClockStarted(true);
			session.setOriginMs(nowMs);
		}
		log.info("[AI] {} [{}] {}", ai.getOwner().getObjectId(), category, message);
		Player admin = session.getAdmin();
		if (admin != null) {
			String line = "[AI " + seconds(nowMs - session.getOriginMs()) + " s " + session.getNpcLabel() + "] " + category + " " + message;
			ChatUtil.split(line).forEach(part -> PacketSendUtility.sendMessage(admin, part));
		}
	}

	/** Lines of these kinds repeat often; a repeat within the window is counted. State changes and movement are written each time. */
	private static boolean collapses(AiLogCategory category) {
		return category != AiLogCategory.STATE && category != AiLogCategory.MOVE;
	}

	private static boolean isPathMessage(String message) {
		return message.startsWith("find path failed") || message.startsWith("navigation result");
	}

	/** The text with numbers and bracket contents removed, so lines that differ only in their values count as the same line. */
	static String normalize(String message) {
		return NUMBERS.matcher(BRACKETS.matcher(message).replaceAll("[]")).replaceAll("#");
	}

	private static String seconds(long milliseconds) {
		return String.format(Locale.ROOT, "%.1f", milliseconds / 1000.0);
	}

	private static String npcLabel(AbstractAI<? extends Creature> ai) {
		String name = ai.getOwner().getName();
		String label = name == null || name.isBlank() ? "id " + ai.getOwner().getObjectId() : name;
		return label.length() > NPC_LABEL_MAX_LENGTH ? label.substring(0, NPC_LABEL_MAX_LENGTH) : label;
	}

	private static String callerOutsideAiCore() {
		return StackWalker.getInstance().walk(frames -> frames
			.filter(frame -> !isAiCore(frame))
			.findFirst()
			.map(AILogger::describeFrame)
			.orElse("unbekannt"));
	}

	private static boolean isAiCore(StackWalker.StackFrame frame) {
		String className = frame.getClassName();
		if (className.startsWith("java."))
			return true;
		return AI_CORE_CLASSES.contains(className) && !frame.getMethodName().startsWith("lambda$");
	}

	private static String describeFrame(StackWalker.StackFrame frame) {
		String className = frame.getClassName();
		String simpleName = className.substring(className.lastIndexOf('.') + 1);
		String method = frame.getMethodName();
		return method.startsWith("lambda$") ? simpleName + " (Lambda)" : simpleName + "." + method;
	}
}
