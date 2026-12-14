package com.aionemu.gameserver.model.gameobjects;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.aionemu.gameserver.controllers.SiegeWeaponController;
import com.aionemu.gameserver.controllers.SummonController;
import com.aionemu.gameserver.controllers.attack.AggroList;
import com.aionemu.gameserver.controllers.attack.PlayerAggroList;
import com.aionemu.gameserver.controllers.movement.SiegeWeaponMoveController;
import com.aionemu.gameserver.controllers.movement.SummonMoveController;
import com.aionemu.gameserver.model.CreatureType;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.SkillElement;
import com.aionemu.gameserver.model.TribeClass;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.container.SummonGameStats;
import com.aionemu.gameserver.model.stats.container.SummonLifeStats;
import com.aionemu.gameserver.model.summons.SkillOrder;
import com.aionemu.gameserver.model.summons.SummonMode;
import com.aionemu.gameserver.model.summons.SummonRelease;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.model.templates.npc.NpcTemplateType;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.utils.idfactory.IDFactory;
import com.aionemu.gameserver.world.WorldPosition;

/**
 * @author ATracer
 */
public class Summon extends Creature {

	private final Player master;
	private SummonMode mode = SummonMode.GUARD;
	private SummonMode modeBeforeRelease = mode;
	private final Queue<SkillOrder> skillOrders = new ConcurrentLinkedQueue<>();
	private SummonRelease pendingRelease;
	private SkillElement alwaysResistElement = SkillElement.NONE;
	private int summonedBySkillId, liveTime;

	public Summon(SummonController controller, SpawnTemplate spawnTemplate, NpcTemplate objectTemplate, Player master, int time) {
		super(IDFactory.getInstance().nextId(), controller, spawnTemplate, objectTemplate, new WorldPosition(spawnTemplate.getWorldId()));
		controller.setOwner(this);
		moveController = controller instanceof SiegeWeaponController ? new SiegeWeaponMoveController(this) : new SummonMoveController(this);
		this.liveTime = time;
		this.master = master;
		setGameStats(new SummonGameStats(this));
		setLifeStats(new SummonLifeStats(this));
		setAlwaysResistElement(objectTemplate);
	}

	private void setAlwaysResistElement(NpcTemplate template) {
		if (template != null) {
			switch (template.getName()) {
				case "earth spirit":
					this.alwaysResistElement = SkillElement.EARTH;
					break;
				case "fire spirit":
					this.alwaysResistElement = SkillElement.FIRE;
					break;
				case "water spirit":
					this.alwaysResistElement = SkillElement.WATER;
					break;
				case "wind spirit":
					this.alwaysResistElement = SkillElement.WIND;
					break;
			}
		}
	}

	@Override
	public boolean isAutoReleaseObjectId() {
		return true;
	}

	@Override
	protected AggroList createAggroList() {
		return new PlayerAggroList(this);
	}

	@Override
	public SummonGameStats getGameStats() {
		return (SummonGameStats) super.getGameStats();
	}

	@Override
	public Player getMaster() {
		return master;
	}

	@Override
	public byte getLevel() {
		return getObjectTemplate().getLevel();
	}

	@Override
	public NpcTemplate getObjectTemplate() {
		return (NpcTemplate) super.getObjectTemplate();
	}

	public int getNpcId() {
		return getObjectTemplate().getTemplateId();
	}

	public String getL10n() {
		return getObjectTemplate().getL10n();
	}

	@Override
	public NpcObjectType getNpcObjectType() {
		return NpcObjectType.SUMMON;
	}

	@Override
	public SummonController getController() {
		return (SummonController) super.getController();
	}

	public SummonMode getMode() {
		return mode;
	}

	/**
	 * @return The mode to report to the master's client, hiding a pending release the master was never told about (see
	 *         {@link com.aionemu.gameserver.services.summons.SummonsService SummonsService}'s handling of {@link com.aionemu.gameserver.model.summons.UnsummonType#isCancelableByMaster()}).
	 */
	public SummonMode getVisibleMode() {
		return isReleaseUncancelable() ? modeBeforeRelease : mode;
	}

	public void setMode(SummonMode mode) {
		if (mode != SummonMode.ATTACK)
			clearSkillOrders();
		if (this.mode != SummonMode.RELEASE)
			modeBeforeRelease = this.mode;
		this.mode = mode;
	}

	@Override
	public boolean isEnemy(Creature creature) {
		return master.isEnemy(creature);
	}

	@Override
	public boolean isEnemyFrom(Npc npc) {
		return master.isEnemyFrom(npc);
	}

	@Override
	public boolean isEnemyFrom(Player player) {
		return master.isEnemyFrom(player, this);
	}

	@Override
	public boolean isPvpTarget(Creature creature) {
		return creature.getMaster() instanceof Player;
	}

	@Override
	public TribeClass getTribe() {
		return master.getTribe();
	}

	public CreatureType getType(Creature creature) {
		boolean friend = master.getRace() == creature.getRace() && !creature.isEnemy(master);
		return friend ? CreatureType.SUPPORT : CreatureType.ATTACKABLE;
	}

	@Override
	public SummonMoveController getMoveController() {
		return (SummonMoveController) super.getMoveController();
	}

	@Override
	public float getX() {
		return moveController instanceof SiegeWeaponMoveController siegeMoveController ? siegeMoveController.currentX() : super.getX();
	}

	@Override
	public float getY() {
		return moveController instanceof SiegeWeaponMoveController siegeMoveController ? siegeMoveController.currentY() : super.getY();
	}

	@Override
	public float getZ() {
		return moveController instanceof SiegeWeaponMoveController siegeMoveController ? siegeMoveController.currentZ() : super.getZ();
	}

	@Override
	public float[] getCoordinates() {
		return moveController instanceof SiegeWeaponMoveController siegeMoveController ? new float[] { siegeMoveController.currentX(), siegeMoveController.currentY(), siegeMoveController.currentZ() } : super.getCoordinates();
	}

	@Override
	public Race getRace() {
		return getMaster().getRace();
	}

	public boolean isPet() {
		return getObjectTemplate().getNpcTemplateType() == NpcTemplateType.SUMMON_PET;
	}

	/**
	 * @return liveTime in sec.
	 */
	public int getLiveTime() {
		return liveTime;
	}

	/**
	 * @param liveTime
	 *          in sec.
	 */
	public void setLiveTime(int liveTime) {
		this.liveTime = liveTime;
	}

	public int getSummonedBySkillId() {
		return summonedBySkillId;
	}

	public void setSummonedBySkillId(int summonedBySkillId) {
		this.summonedBySkillId = summonedBySkillId;
	}

	/**
	 * An instant release supersedes a scheduled one, a release which already started can never be superseded.
	 *
	 * @return True if the caller may go on releasing this summon.
	 */
	public boolean registerRelease(SummonRelease release) {
		if (pendingRelease != null) {
			if (pendingRelease.hasStarted() || !release.getUnsummonType().isInstant())
				return false;
			pendingRelease.cancel();
		}
		pendingRelease = release;
		return true;
	}

	/**
	 * @return True if the given release is still the pending one, meaning the caller may go on despawning this summon.
	 */
	public boolean startRelease(SummonRelease release) {
		if (pendingRelease != release)
			return false;
		release.markStarted();
		return true;
	}

	public void cancelReleaseByMaster() {
		if (pendingRelease != null && pendingRelease.isCancelableByMaster() && pendingRelease.cancel())
			pendingRelease = null;
	}

	public boolean isReleaseUncancelable() {
		SummonRelease release = pendingRelease;
		return release != null && !release.isCancelableByMaster();
	}

	public boolean isBeingReleased() {
		return pendingRelease != null;
	}

	public void addSkillOrder(int skillId, int skillLvl, Creature target, int hate, boolean release) {
		skillOrders.add(new SkillOrder(skillId, skillLvl, target, hate, release));
	}

	public SkillOrder retrieveNextSkillOrder() {
		return skillOrders.poll();
	}

	public SkillOrder getNextSkillOrder() {
		return skillOrders.peek();
	}

	public void clearSkillOrders() {
		skillOrders.clear();
	}

	public SkillElement getAlwaysResistElement() {
		return alwaysResistElement;
	}
}
