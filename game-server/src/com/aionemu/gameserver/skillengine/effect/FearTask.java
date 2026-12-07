package com.aionemu.gameserver.skillengine.effect;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.taskmanager.tasks.CreatureMoveNotifier;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.geo.GeoService;

record FearTask(Effect effect, Creature effector, Creature effected) implements Runnable {
	//The flee point is farther than the target travels per tick (1 sec):
	//the target never reaches it between ticks and keeps running smoothly.
	private static final float FLEE_SECONDS = 2.5f;

	@Override
	public void run() {
		NpcAI npcAI = effected instanceof Npc npc && npc.getAi() instanceof NpcAI ai ? ai : null;
		if (npcAI != null)
			ThreadPoolManager.getInstance().execute(() -> npcAI.getWorkQueue().run(() -> tick(npcAI)));
		else
			tick(null);
	}

	private void tick(NpcAI npcAI) {
		if (effect.isEnding())
			return;
		if (npcAI == null && (!effected.isSpawned() || effected.isDead() || !effected.canPerformMove()))
			return;
		if (npcAI != null && !npcAI.isInState(AIState.FEAR))
			return;
		if (effected.getEffectController().isUnderFear() && PositionUtil.isInRange(effected, effector, 40)) {
			float angle = PositionUtil.calculateAngleFrom(effector, effected);
			float maxDistance = effected.getGameStats().getMovementSpeedFloat() * FLEE_SECONDS;
			Vector3f closestCollision = GeoService.getInstance().findMovementCollision(effected, angle, maxDistance);
			if (effected instanceof Npc npc) {
				if (effect.isEnding())
					return;
				npc.getMoveController().moveToPoint(closestCollision.getX(), closestCollision.getY(), closestCollision.getZ());
			} else {
				byte moveAwayHeading = PositionUtil.convertAngleToHeading(angle);
				effected.getMoveController().setNewDirection(closestCollision.getX(), closestCollision.getY(), closestCollision.getZ(), moveAwayHeading);
				effected.getMoveController().startMovingToDestination();
				// like the original, every fear step tells the NPCs where the player or summon is (once per second). The original sets the position to
				// the step's target at once and checks there; we move it in 200 ms steps and check at the current position instead.
				effected.updateKnownlist();
				CreatureMoveNotifier.notifyMove(effected);
			}
		}
	}
}
