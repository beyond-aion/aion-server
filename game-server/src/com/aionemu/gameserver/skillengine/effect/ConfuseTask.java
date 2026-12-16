package com.aionemu.gameserver.skillengine.effect;

import java.util.ArrayList;
import java.util.List;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

final class ConfuseTask extends ForcedMovementTask {

	/** A confused creature stands still, staggers off in a random direction or attacks whatever is next to it, with about equal chances. */
	private static final int STAND_CHANCE = 33;
	private static final int MOVE_CHANCE = 34;
	/** Maximum heading deviation from the direction the creature faces, in heading units (3° each), one entry per attempt. */
	private static final byte[] HEADING_DEVIATIONS = { 30, 30, 30, 30 };

	ConfuseTask(Creature effected) {
		super(effected);
	}

	/**
	 * A fear on top of the confusion moves him on its own, and two tasks dropping and stepping him at the same time would each undo the other.
	 */
	@Override
	protected boolean isInControl() {
		return effected.getEffectController().isConfused() && !effected.getEffectController().isUnderFear();
	}

	@Override
	protected boolean act() {
		int roll = Rnd.get(0, 100);
		if (roll < STAND_CHANCE)
			return false;
		if (roll < STAND_CHANCE + MOVE_CHANCE)
			return step(effected.getHeading(), HEADING_DEVIATIONS);
		attackAnyoneInReach();
		return false;
	}

	/**
	 * Attacks a random living enemy in attack range, the effector included.
	 * <p>
	 * Better than retail: retail takes the first enemy in its world cell order and checks line of sight only when the hit lands, so an
	 * enemy behind a wall can be picked and the tick passes without a hit while a visible one stands next to it. Here only visible
	 * enemies are candidates and one of them is picked at random. To go back, drop the canSee filter and take the first candidate.
	 */
	private void attackAnyoneInReach() {
		Player player = (Player) effected;
		// the attack skips the checks of an attack he asked for, so the ones which do not concern his own control over himself are made here
		if (player.isDeadOrDoomed() || player.isCasting() || player.getTransformModel().cantAttack())
			return;
		float attackRange = player.getGameStats().getAttackRange().getCurrent() / 1000f;
		List<Creature> targets = new ArrayList<>();
		player.getKnownList().forEachObject(object -> {
			if (object instanceof Creature creature && !creature.isDeadOrDoomed() && player.isEnemy(creature) && player.canTarget(creature)
				&& !(creature instanceof Player target && target.isUsingFlightTransporterOrWindstream())
				&& PositionUtil.isInAttackRange(player, creature, attackRange) && GeoService.getInstance().canSee(player, creature))
				targets.add(creature);
		});
		if (targets.isEmpty())
			return;
		Creature target = Rnd.get(targets);
		effected.setTarget(target);
		effected.getController().attackTarget(target, 0, true);
	}
}
