package instance.pvp;

import static com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.instance.handlers.GeneralInstanceHandler;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.instance.InstanceProgressionType;
import com.aionemu.gameserver.model.instance.InstanceScoreType;
import com.aionemu.gameserver.model.instance.instancescore.InstanceScore;
import com.aionemu.gameserver.model.instance.instancescore.PvpInstanceScore;
import com.aionemu.gameserver.model.instance.playerreward.PvpInstancePlayerReward;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.instanceinfo.PvpInstanceScoreWriter;
import com.aionemu.gameserver.network.aion.serverpackets.SM_INSTANCE_SCORE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.abyss.AbyssPointsService;
import com.aionemu.gameserver.services.abyss.GloryPointsService;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.services.player.PlayerReviveService;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.WorldMapInstance;

/**
 * Super class for all newer PvP instances introduced by 4.x updates:<br>
 * - Idgel Dome<br>
 * - Engulfed Ophidan Bridge<br>
 * - Kamar Battlefield<br>
 * - Iron Wall Warfront<br>
 * Timings and scores are per battleground, see retail instant_dungeon_battleground.xml (field names in the hook comments).
 *
 * @author Estrayl
 */
public abstract class BasicPvpInstance extends GeneralInstanceHandler {

	protected final List<Future<?>> tasks = new ArrayList<>();
	protected final int raceStartPosition = Rnd.nextInt(2);
	protected PvpInstanceScore<PvpInstancePlayerReward> instanceScore;
	protected long startTime;

	public BasicPvpInstance(WorldMapInstance instance) {
		super(instance);
	}

	@Override
	public void onInstanceCreate() {
		if (instanceScore == null)
			return;

		instanceScore.addPointsByRace(Race.ELYOS, getBaseScore());
		instanceScore.addPointsByRace(Race.ASMODIANS, getBaseScore());
		updateProgress(InstanceProgressionType.REINFORCE_MEMBER);
		spawnFactionRelatedNpcs();
		tasks.add(ThreadPoolManager.getInstance().schedule(this::startPreparation, getReinforceMemberPhaseDelay()));
	}

	protected void spawnFactionRelatedNpcs() {
	}

	private void startPreparation() {
		updateProgress(InstanceProgressionType.PREPARING);
		instance.getPlayersInside().forEach(this::portToStartPosition); // split the alliance groups, no teleport once the battle runs
		tasks.add(ThreadPoolManager.getInstance().schedule(this::onStart, getPreparingPhaseDelay()));
	}

	protected void onStart() {
	}

	protected synchronized void onStop(boolean isBossKilled) {
		if (instanceScore.getInstanceProgressionType() == InstanceProgressionType.END_PROGRESS)
			return;
		cancelTasks();
		updateProgress(InstanceProgressionType.END_PROGRESS);

		Race winningRace = instanceScore.getRaceWithHighestPoints();
		instance.forEachPlayer(p -> setAndDistributeRewards(p, instanceScore.getPlayerReward(p.getObjectId()), winningRace, isBossKilled));
		instance.forEachNpc(npc -> npc.getController().delete());
		tasks.add(ThreadPoolManager.getInstance().schedule(() -> instance.getPlayersInside().forEach(this::revivePlayerOnEnd), 10000));
		tasks.add(ThreadPoolManager.getInstance().schedule(() -> instance.getPlayersInside().forEach(this::leaveInstance), 60000));
	}

	protected abstract void setAndDistributeRewards(Player player, PvpInstancePlayerReward reward, Race winningRace, boolean isBossKilled);

	protected void distributeRewards(Player player, PvpInstancePlayerReward reward) {
		PacketSendUtility.sendPacket(player, new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.SHOW_REWARD, player.getObjectId(), 0), getTime()));
		AbyssPointsService.addAp(player, Rates.AP_DREDGION.calcResult(player, reward.getBaseAp() + reward.getBonusAp()));
		int gpToAdd = reward.getBaseGp() + reward.getBonusGp();
		if (gpToAdd > 0)
			GloryPointsService.addGp(player.getObjectId(), Rates.GP.calcResult(player, gpToAdd));
		if (reward.getReward1ItemId() > 0)
			ItemService.addItem(player, reward.getReward1ItemId(), reward.getReward1Count() + reward.getReward1BonusCount(), true);
		if (reward.getReward2ItemId() > 0)
			ItemService.addItem(player, reward.getReward2ItemId(), reward.getReward2Count() + reward.getReward2BonusCount(), true);
		if (reward.getReward3ItemId() > 0)
			ItemService.addItem(player, reward.getReward3ItemId(), reward.getReward3Count(), true);
		if (reward.getReward4ItemId() > 0)
			ItemService.addItem(player, reward.getReward4ItemId(), reward.getReward4Count(), true);
		if (reward.getBonusRewardItemId() > 0)
			ItemService.addItem(player, reward.getBonusRewardItemId(), reward.getBonusRewardCount(), true);
	}

	@Override
	public void leaveInstance(Player player) {
		if (instance.equals(player.getWorldMapInstance()))
			TeleportService.moveToInstanceExit(player, mapId, player.getRace());
	}

	@Override
	public void onLeaveInstance(Player player) {
		super.onLeaveInstance(player);
		PvpInstancePlayerReward reward = instanceScore.getPlayerReward(player.getObjectId());
		if (reward != null && instanceScore.getInstanceProgressionType() != InstanceProgressionType.END_PROGRESS)
			instanceScore.removePlayerReward(reward);
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.PLAYER_QUIT, player.getObjectId(), 0), getTime()));
	}

	@SuppressWarnings("lossy-conversions")
	@Override
	public boolean onDie(Player victim, Creature lastAttacker) {
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_PLAYER_BUFF_STATUS, victim.getObjectId(), 60), getTime()));
		if (lastAttacker instanceof Player killer && killer.getRace() != victim.getRace()) {
			int killPoints = getPlayerKillPoints(killer);
			if (victim.getAbyssRank().getRank().getId() - killer.getAbyssRank().getRank().getId() >= 4)
				killPoints *= 1.6f;

			updatePoints(killer, killer.getRace(), null, killPoints, false, true);
		}

		if (getDeathScore() > 0)
			updatePoints(victim, victim.getRace(), null, -getDeathScore(), true, false);
		return true;
	}

	@Override
	public boolean onReviveEvent(Player player) {
		PacketSendUtility.sendPacket(player, STR_REBIRTH_MASSAGE_ME());
		PlayerReviveService.revive(player, 100, 100, false, 0);
		player.getGameStats().updateStatsAndSpeedVisually();
		portToStartPosition(player);
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_PLAYER_BUFF_STATUS, player.getObjectId(), 0), getTime()));
		return true;
	}

	@Override
	public void onEnterInstance(Player player) {
		if (!instanceScore.containsPlayer(player.getObjectId()))
			instanceScore.addPlayerReward(new PvpInstancePlayerReward(player.getObjectId(), player.getRace()));

		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.INIT_PLAYER, player.getObjectId(), 0), getTime()));
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_INSTANCE_BUFFS_AND_SCORE, instance.getPlayersInside()), getTime()));
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_PLAYER_BUFF_STATUS, player.getObjectId(), 0), getTime()));
	}

	@Override
	public void onInstanceDestroy() {
		cancelTasks();
	}

	/**
	 * adjust_time
	 */
	protected int getReinforceMemberPhaseDelay() {
		return 0;
	}

	/**
	 * wait_time
	 */
	protected int getPreparingPhaseDelay() {
		return 60000;
	}

	/**
	 * limit_time
	 */
	protected abstract int getBattleDuration();

	/**
	 * base_score
	 */
	protected int getBaseScore() {
		return 0;
	}

	/**
	 * pc_kill_score, used until {@link #getScoreModStartTime()} and on a tie
	 */
	protected abstract int getKillScore();

	/**
	 * pc_die_score
	 */
	protected int getDeathScore() {
		return 0;
	}

	/**
	 * scoremod_starttime
	 */
	protected abstract int getScoreModStartTime();

	/**
	 * scoremod_win, assumed to go to the trailing faction (comeback rule), the client text is unverified
	 */
	protected abstract int getTrailingKillScore();

	/**
	 * scoremod_lose, assumed to go to the leading faction
	 */
	protected abstract int getLeadingKillScore();

	/**
	 * score_limit_gap: the battle ends once one faction leads by this many points
	 */
	protected int getScoreLimitGap() {
		return Integer.MAX_VALUE;
	}

	private int getPlayerKillPoints(Player killer) {
		Race leadingRace = instanceScore.getRaceWithHighestPoints();
		if (getElapsedBattleTime() < getScoreModStartTime() || leadingRace == Race.NONE)
			return getKillScore();
		return killer.getRace() == leadingRace ? getLeadingKillScore() : getTrailingKillScore();
	}

	/**
	 * @return Milliseconds since the battle (START_PROGRESS) began, or 0 if it is not running.
	 */
	protected long getElapsedBattleTime() {
		return instanceScore.isStartProgress() ? System.currentTimeMillis() - startTime : 0;
	}

	protected int getTime() {
		int current = (int) (System.currentTimeMillis() - startTime);
		return switch (instanceScore.getInstanceProgressionType()) {
			case REINFORCE_MEMBER -> getReinforceMemberPhaseDelay() - current;
			case PREPARING -> getPreparingPhaseDelay() - current;
			case START_PROGRESS, END_PROGRESS -> getBattleDuration() - current;
		};
	}

	protected void updateProgress(InstanceProgressionType progressionType) {
		instanceScore.setInstanceProgressionType(progressionType);
		startTime = System.currentTimeMillis(); // Reset start time
		sendPacket(
			new SM_INSTANCE_SCORE(instance.getMapId(), new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_INSTANCE_PROGRESS), getTime()));
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_ALL_PLAYER_INFO, instance.getPlayersInside()), getTime()));
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_INSTANCE_BUFFS_AND_SCORE, instance.getPlayersInside()), getTime()));
	}

	protected void updatePoints(Player player, Race race, String npcL10n, int points) {
		updatePoints(player, race, npcL10n, points, false, false);
	}

	protected void updatePoints(Player player, Race race, String npcL10n, int points, boolean isVictim, boolean shouldRewardPvpKill) {
		if (!instanceScore.isStartProgress())
			return;

		instanceScore.addPointsByRace(race, points);
		if (player != null) {
			PvpInstancePlayerReward pReward = instanceScore.getPlayerReward(player.getObjectId());
			pReward.addPoints(points);
			if (isVictim) {
				sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_LOSE_SCORE_ENEMY(player.getName(), race.getL10n(), points));
			} else {
				if (shouldRewardPvpKill) {
					instanceScore.incrementKillsByRace(race);
					pReward.addPvPKill();
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_GET_SCORE_FOR_ENEMY(points));
				} else if (npcL10n != null) {
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_GET_SCORE(npcL10n, points));
				}
			}
		}
		sendPacket(
			new SM_INSTANCE_SCORE(instance.getMapId(), new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_FACTION_SCORE, race), getTime()));
		sendPacket(new SM_INSTANCE_SCORE(instance.getMapId(),
			new PvpInstanceScoreWriter(instanceScore, InstanceScoreType.UPDATE_ALL_PLAYER_INFO, instance.getPlayersInside()), getTime()));
		if (Math.abs(instanceScore.getElyosPoints() - instanceScore.getAsmodiansPoints()) >= getScoreLimitGap())
			onStop(false);
	}

	protected void revivePlayerOnEnd(Player player) {
		if (player.isDead())
			PlayerReviveService.duelRevive(player);
	}

	protected void sendPacket(AionServerPacket packet) {
		PacketSendUtility.broadcastToMap(instance, packet);
	}

	protected void cancelTasks() {
		for (Future<?> task : tasks)
			if (task != null && !task.isCancelled())
				task.cancel(true);
	}

	@Override
	public InstanceScore<?> getInstanceScore() {
		return instanceScore;
	}
}
