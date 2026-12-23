package com.aionemu.gameserver.services;

import java.util.List;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_FORCED_MOVE;
import com.aionemu.gameserver.skillengine.effect.*;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.World;

/**
 * Moves a player who is knocked back early, so the move is shown before the hit, as in the original. The forced move is not sent again at the hit.
 */
public class EarlyForcedMoveService {

	private static final List<Class<? extends EffectTemplate>> KNOCKBACK_TEMPLATES = List.of(StaggerEffect.class, StumbleEffect.class, PulledEffect.class,
			OpenAerialEffect.class);

	/**
	 * @param effects       the effects of the cast
	 * @param hitTimeMillis the hit time of the cast that is sent to the client
	 * @param positionSent  true if the packet sent to the client for these effects carries their target positions, so a move before the hit is already known
	 *                      to the client
	 */
	public static void schedule(List<Effect> effects, int hitTimeMillis, boolean positionSent) {
		int delay = HitDelayService.earlyForcedMoveDelayMillis(hitTimeMillis);
		long lockUntilMillis = System.currentTimeMillis() + hitTimeMillis;
		for (Effect effect : effects) {
			Effect carrier = findKnockbackCarrier(effect);
			if (carrier == null)
				continue;
			effect.getEffected().getEffectController().lockForcedMove(lockUntilMillis);
			if (!(effect.getEffected() instanceof Player player))
				continue;
			if (delay >= 0) {
				markHandled(effect);
				scheduleMove(player, carrier, delay);
			} else if (positionSent) {
				markHandled(effect);
			}
		}
	}

	/**
	 * @return the effect which holds the knockback template, the effect itself or its sub effect, or null if there is none
	 */
	private static Effect findKnockbackCarrier(Effect effect) {
		if (hasKnockback(effect))
			return effect;
		Effect subEffect = effect.getSubEffect();
		if (subEffect != null && !effect.isSubEffectAbortedBySubConditions() && hasKnockback(subEffect))
			return subEffect;
		return null;
	}

	/**
	 * A simple move back only sets the target position of a sub effect, so it counts only there.
	 */
	private static boolean hasKnockback(Effect effect) {
		if (KNOCKBACK_TEMPLATES.stream().anyMatch(type -> hasTemplate(effect, type)))
			return true;
		return effect.isSubEffect() && hasTemplate(effect, SimpleRootEffect.class);
	}

	private static boolean hasTemplate(Effect effect, Class<? extends EffectTemplate> type) {
		for (EffectTemplate template : effect.getSuccessEffects()) {
			if (type.isInstance(template))
				return true;
		}
		return false;
	}

	/**
	 * @return True if the cast result packet carries the target position of the effect, as the client then already knows the move
	 */
	public static boolean castResultCarriesPosition(Effect effect) {
		int spellStatusId = effect.getSpellStatus().getId();
		if (spellStatusId == 1 || spellStatusId == 2 || spellStatusId == 4 || spellStatusId == 8)
			return true;
		if (spellStatusId == 16)
			return false;
		return switch (effect.getSubEffectType()) {
			case PULL, PULL_NPC, SIMPLE_MOVE_BACK -> true;
			default -> false;
		};
	}

	private static void markHandled(Effect effect) {
		effect.setForcedMoveHandled(true);
		if (effect.getSubEffect() != null)
			effect.getSubEffect().setForcedMoveHandled(true);
	}

	private static void scheduleMove(Player player, Effect carrier, int delayMillis) {
		float x = carrier.getTargetX();
		float y = carrier.getTargetY();
		float z = carrier.getTargetZ();
		Creature effector = carrier.isReflected() && hasTemplate(carrier, PulledEffect.class) ? carrier.getOriginalEffected() : carrier.getEffector();
		int forcedMoveType = carrier.getForcedMoveType();
		ThreadPoolManager.getInstance().schedule(() -> {
			if (player.isDead() || !player.isSpawned())
				return;
			player.getMoveController().clearPrediction();
			player.getController().onStopMoveFromClient();
			World.getInstance().updatePosition(player, x, y, z, player.getHeading());
			PacketSendUtility.broadcastPacketAndReceive(player, new SM_FORCED_MOVE(effector, player.getObjectId(), x, y, z, forcedMoveType));
		}, delayMillis);
	}
}
