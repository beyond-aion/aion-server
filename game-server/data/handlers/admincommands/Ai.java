package admincommands;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.*;
import com.aionemu.gameserver.ai.event.AIEventLog;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.model.animations.ObjectDeleteAnimation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.chathandlers.AdminCommand;
import com.aionemu.gameserver.world.World;

/**
 * @author ATracer, Neon
 */
public class Ai extends AdminCommand {

	public Ai() {
		super("ai", "Modifies and shows AI details.", """
			info - Show the AI state, target, hate, speed, step and skill of your target.
			set <aiName> - Changes the AI of your target.
			state <stateName> [substateName] - Changes the AI state.
			event <eventName> - Fires the AI event for the given name.
			event2 <eventName> <creatureObjId> - Fires the creature AI event for the given name and creature.
			events - Shows last AI events for your target.
			log - Toggles the AI log of your target (state, target, skill, flee and return lines in your chat).
			log <kind>... - Adds kinds to the log: state, target, skill, flee, attack, path, move, event.
			log all - Shows all kinds. log off - Stops the log of your target.
			<createlog|eventlog|movelog> - Toggles logging on and off (movelog is needed for move and path lines).
			marker [text] - Prints a marker with the optional text in log.
			""");
	}

	@Override
	public void execute(Player admin, String... params) {
		if (params.length == 0) {
			sendInfo(admin);
			return;
		}

		if (params[0].equalsIgnoreCase("createlog")) {
			AIConfig.ONCREATE_DEBUG = !AIConfig.ONCREATE_DEBUG;
			sendInfo(admin, "New createlog value: " + AIConfig.ONCREATE_DEBUG);
		} else if (params[0].equalsIgnoreCase("eventlog")) {
			AIConfig.EVENT_DEBUG = !AIConfig.EVENT_DEBUG;
			sendInfo(admin, "New eventlog value: " + AIConfig.EVENT_DEBUG);
		} else if (params[0].equalsIgnoreCase("movelog")) {
			AIConfig.MOVE_DEBUG = !AIConfig.MOVE_DEBUG;
			sendInfo(admin, "New movelog value: " + AIConfig.MOVE_DEBUG);
		} else if (params[0].equalsIgnoreCase("marker")) {
			if (params.length > 1)
				LoggerFactory.getLogger(AILogger.class).info("[AI] marker: {}", join(params, 1));
			else
				LoggerFactory.getLogger(AILogger.class).info("[AI] marker");
		} else {
			if (!(admin.getTarget() instanceof Creature npc) || npc instanceof Player) {
				PacketSendUtility.sendPacket(admin, SM_SYSTEM_MESSAGE.STR_INVALID_TARGET());
				return;
			}
			if (params[0].equalsIgnoreCase("info")) {
				sendInfo(admin, AiInfoReport.describe(npc));
			} else if (params[0].equalsIgnoreCase("log")) {
				changeLog(admin, npc, params);
			} else if (params[0].equalsIgnoreCase("events")) {
				AIEventLog eventLog = npc.getAi().getEventLog();
				if (eventLog == null || eventLog.isEmpty()) {
					sendInfo(admin, "No events logged" + (AIConfig.EVENT_DEBUG ? "" : " (enable event logging via eventlog parameter)"));
				} else {
					for (AIEventType eventType : eventLog) {
						sendInfo(admin, "EVENT: " + eventType.name());
					}
				}
			} else if (params.length > 1) {
				String param1 = params[1];
				if (params[0].equalsIgnoreCase("set")) {
					String aiName = param1;
					AI newAi = AIEngine.getInstance().newAI(aiName, npc);
					try {
						Field aiField = npc.getClass().getSuperclass().getDeclaredField("ai");
						aiField.setAccessible(true);
						World.getInstance().despawn(npc, ObjectDeleteAnimation.NONE);
						aiField.set(npc, newAi);
						World.getInstance().spawn(npc); // properly init AI states
						sendInfo(admin, "Npc now has AI " + newAi.getClass().getSimpleName());
					} catch (NoSuchFieldException | SecurityException | IllegalAccessException e) {
						LoggerFactory.getLogger(Ai.class).error("", e);
						sendInfo(admin, "Error changing AI (see logs)");
					}
				} else if (params[0].equalsIgnoreCase("event")) {
					AIEventType eventType = AIEventType.valueOf(param1.toUpperCase());
					npc.getAi().onGeneralEvent(eventType);
				} else if (params[0].equalsIgnoreCase("event2")) {
					Creature creature = params.length < 3 ? null : (Creature) World.getInstance().findVisibleObject(Integer.parseInt(params[2]));
					if (creature == null)
						sendInfo(admin, "Please provide a valid creature object ID");
					else {
						AIEventType eventType = AIEventType.valueOf(param1.toUpperCase());
						npc.getAi().onCreatureEvent(eventType, creature);
					}
				} else if (params[0].equalsIgnoreCase("state")) {
					AIState state;
					try {
						state = AIState.valueOf(param1.toUpperCase());
					} catch (IllegalArgumentException e) {
						sendInfo(admin, "Unknown AI state " + param1 + ", valid: " + Arrays.toString(AIState.values()));
						return;
					}
					npc.getAi().setStateIfNot(state);
					if (params.length > 2) {
						AISubState substate;
						try {
							substate = AISubState.valueOf(params[2].toUpperCase());
						} catch (IllegalArgumentException e) {
							sendInfo(admin, "Unknown AI substate " + params[2] + ", valid: " + Arrays.toString(AISubState.values()));
							return;
						}
						npc.getAi().setSubStateIfNot(substate);
					}
				}
			} else {
				sendInfo(admin);
			}
		}
	}

	/**
	 * "log" toggles the standard kinds. "log off" stops, "log all" shows every kind, and "log &lt;kind&gt;..." adds the named kinds to the standard ones or to a
	 * running log.
	 */
	private static void changeLog(Player admin, Creature npc, String... params) {
		AbstractAI<? extends Creature> ai = npc.getAi();
		if (params.length == 1) {
			if (ai.isLogging()) {
				AILogger.disable(ai);
				sendInfo(admin, "AI log off");
			} else {
				AILogger.enable(ai, admin, AILogger.standardCategories());
				sendInfo(admin, "AI log on: " + describeKinds(AILogger.standardCategories()));
			}
			return;
		}
		String word = params[1];
		if (word.equalsIgnoreCase("off")) {
			AILogger.disable(ai);
			sendInfo(admin, "AI log off");
			return;
		}
		if (word.equalsIgnoreCase("all")) {
			AILogger.enable(ai, admin, EnumSet.allOf(AiLogCategory.class));
			sendInfo(admin, "AI log on: " + describeKinds(AILogger.activeCategories(ai)));
			return;
		}
		Set<AiLogCategory> kinds = EnumSet.noneOf(AiLogCategory.class);
		for (int i = 1; i < params.length; i++) {
			AiLogCategory kind = AILogger.parseCategory(params[i]);
			if (kind == null) {
				sendInfo(admin, "Unknown AI log kind " + params[i] + ", valid: state, target, skill, flee, attack, path, move, event, all, off");
				return;
			}
			kinds.add(kind);
		}
		AILogger.addCategories(ai, admin, kinds);
		sendInfo(admin, "AI log on: " + describeKinds(AILogger.activeCategories(ai)));
		if (!AIConfig.MOVE_DEBUG && (kinds.contains(AiLogCategory.MOVE) || kinds.contains(AiLogCategory.PATH)))
			sendInfo(admin, "Move and path lines need the movelog setting (AIConfig.MOVE_DEBUG), it is off now");
	}

	private static String describeKinds(Set<AiLogCategory> kinds) {
		return kinds.stream().map(AiLogCategory::name).collect(Collectors.joining(", "));
	}

}
