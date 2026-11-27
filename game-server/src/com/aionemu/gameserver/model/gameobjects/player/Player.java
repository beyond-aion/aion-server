package com.aionemu.gameserver.model.gameobjects.player;

import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.aionemu.gameserver.configs.administration.AdminConfig;
import com.aionemu.gameserver.configs.main.SecurityConfig;
import com.aionemu.gameserver.controllers.FlyController;
import com.aionemu.gameserver.controllers.PlayerController;
import com.aionemu.gameserver.controllers.attack.AggroList;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.controllers.attack.PlayerAggroList;
import com.aionemu.gameserver.controllers.effect.PlayerEffectController;
import com.aionemu.gameserver.controllers.movement.PlayerMoveController;
import com.aionemu.gameserver.controllers.observer.ActionObserver;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.Gender;
import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.TribeClass;
import com.aionemu.gameserver.model.account.Account;
import com.aionemu.gameserver.model.account.PlayerAccountData;
import com.aionemu.gameserver.model.actions.PlayerActions;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.animations.ArrivalAnimation;
import com.aionemu.gameserver.model.gameobjects.*;
import com.aionemu.gameserver.model.gameobjects.player.AbyssRank.AbyssRankUpdateType;
import com.aionemu.gameserver.model.gameobjects.player.emotion.EmotionList;
import com.aionemu.gameserver.model.gameobjects.player.motion.MotionList;
import com.aionemu.gameserver.model.gameobjects.player.npcFaction.NpcFactions;
import com.aionemu.gameserver.model.gameobjects.player.title.TitleList;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.gameobjects.state.FlyState;
import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.model.items.ItemCooldown;
import com.aionemu.gameserver.model.items.storage.LegionStorageProxy;
import com.aionemu.gameserver.model.items.storage.PlayerStorage;
import com.aionemu.gameserver.model.items.storage.Storage;
import com.aionemu.gameserver.model.items.storage.StorageType;
import com.aionemu.gameserver.model.skill.PlayerSkillList;
import com.aionemu.gameserver.model.stats.container.PlayerGameStats;
import com.aionemu.gameserver.model.stats.container.PlayerLifeStats;
import com.aionemu.gameserver.model.team.TeamMember;
import com.aionemu.gameserver.model.team.TemporaryPlayerTeam;
import com.aionemu.gameserver.model.team.alliance.PlayerAlliance;
import com.aionemu.gameserver.model.team.alliance.PlayerAllianceGroup;
import com.aionemu.gameserver.model.team.group.PlayerGroup;
import com.aionemu.gameserver.model.team.legion.Legion;
import com.aionemu.gameserver.model.team.legion.LegionMember;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.flypath.FlyPathEntry;
import com.aionemu.gameserver.model.templates.item.ItemAttackType;
import com.aionemu.gameserver.model.templates.item.ItemUseLimits;
import com.aionemu.gameserver.model.templates.npc.NpcTemplateType;
import com.aionemu.gameserver.model.templates.ride.RideInfo;
import com.aionemu.gameserver.model.templates.zone.ZoneType;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ASCENSION_MORPH;
import com.aionemu.gameserver.network.aion.serverpackets.SM_STATS_INFO;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.DuelService;
import com.aionemu.gameserver.services.ExchangeService;
import com.aionemu.gameserver.services.HousingService;
import com.aionemu.gameserver.services.panesterra.ahserion.PanesterraFaction;
import com.aionemu.gameserver.skillengine.condition.ChainCondition;
import com.aionemu.gameserver.skillengine.effect.RebirthEffect;
import com.aionemu.gameserver.skillengine.model.ChainSkills;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.skillengine.task.AbstractInteractionTask;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.audit.MotionAuditTrail;
import com.aionemu.gameserver.world.WorldMapType;
import com.aionemu.gameserver.world.WorldPosition;

/**
 * This class is representing Player object, it contains all needed data.
 * 
 * @author -Nemesiss-, SoulKeeper, alexa026, cura
 */
public class Player extends Creature {

	/**
	 * Round trip allowance of {@link #isHitTimeBoostedOnClient} when the network layer cannot measure the connection, and the most it may grow to
	 * when it can.
	 */
	private static final int HIT_TIME_BOOST_MAX_ROUND_TRIP_TOLERANCE_MILLIS = 300;

	public volatile RideInfo ride;

	private final PlayerAccountData playerAccountData;
	private final Account playerAccount;
	private final Object itemSaveLock = new Object();
	private LegionMember legionMember;

	private Macros macros;
	private PlayerSkillList skillList;
	private FriendList friendList;
	private BlockList blockList;
	private PetList toyPetList;
	private Mailbox mailbox;
	private PrivateStore store;
	private TitleList titleList;
	private QuestStateList questStateList;
	private RecipeList recipeList;
	private List<House> houses;

	private ResponseRequester requester;
	private boolean lookingForGroup = false;
	private final Equipment equipment;
	private final Storage inventory;
	private final Storage regularWarehouse;
	private final Storage[] petBags = new Storage[StorageType.PET_BAG_MAX - StorageType.PET_BAG_MIN + 1];
	private final Storage[] cabinets = new Storage[StorageType.HOUSE_WH_MAX - StorageType.HOUSE_WH_MIN + 1];

	private PlayerSettings playerSettings;

	private PlayerGroup playerGroup;
	private PlayerAllianceGroup playerAllianceGroup;

	private AbyssRank abyssRank;
	private NpcFactions npcFactions;

	private int flyState = 0;
	private FlyController flyController;
	private volatile AbstractInteractionTask interactionTask;
	private FlightPath flightPath;
	private Summon summon;
	private Pet pet;
	private Kisk kisk;
	private boolean isResByPlayer = false;
	private int resurrectionSkill = 0;
	private boolean isFlyingBeforeDeath = false;
	private Npc postman = null;
	private StorageManager storageManager;
	private boolean isInResurrectPosState = false;
	private float resPosX = 0;
	private float resPosY = 0;
	private float resPosZ = 0;

	private int abyssRankListUpdateMask = 0;

	private BindPointPosition bindPoint;

	private final Map<Integer, ItemCooldown> itemCoolDowns = new ConcurrentHashMap<>();
	private final PortalCooldownList portalCooldownList;
	private final Cooldowns craftCooldowns;
	private final Cooldowns houseObjectCooldowns;
	private long nextSkillUse;
	private long nextAttackUse;
	private MotionAuditTrail motionAuditTrail;
	private SkillTemplate lastSkill;
	private long hitTimeBoostExpireTimeMillis;
	private float hitTimeBoostCastSpeed;
	private ChainSkills chainSkills;
	private final Map<AttackStatus, Long> lastCounterSkill = new HashMap<>();

	private long prisonEndTimeMillis = 0;
	private long gatherRestrictionMillis;
	private long quitCountdownStartMillis;
	private long quitBlockedUntilMillis;
	private String captchaWord;
	private byte[] captchaImage;

	/**
	 * Connection of this Player.
	 */
	private AionConnection clientConnection;

	private EmotionList emotions;
	private MotionList motions;

	private long flyReuseTime;

	private boolean isMentor;

	private long lastMsgTime = 0;
	private int floodMsgCount = 0;

	private int lootingNpcOid;
	private RebirthEffect rebirthEffect;

	private byte portAnimation;
	private boolean isInSprintMode;
	private volatile boolean ascensionMorphed;
	private List<ActionObserver> rideObservers;

	private int battleReturnMap;
	private float[] battleReturnCoords;
	private int robotId;
	private boolean isInFfaTeamMode;
	private final AtomicInteger customStates = new AtomicInteger();
	private PanesterraFaction panesterraFaction;

	public Player(PlayerAccountData playerAccountData, Account account) {
		super(playerAccountData.getPlayerCommonData().getPlayerObjId(), new PlayerController(), null, playerAccountData.getPlayerCommonData(),
			null, false);
		this.playerAccountData = playerAccountData;
		this.playerAccount = account;

		this.requester = new ResponseRequester(this);
		this.questStateList = new QuestStateList();
		this.titleList = new TitleList();
		this.equipment = new Equipment(this);
		this.inventory = new PlayerStorage(this, StorageType.CUBE);
		this.regularWarehouse = new PlayerStorage(this, StorageType.REGULAR_WAREHOUSE);
		for (int i = 0; i < petBags.length; i++)
			petBags[i] = new PlayerStorage(this, StorageType.getStorageTypeById(StorageType.PET_BAG_MIN + i));
		for (int i = 0; i < cabinets.length; i++)
			cabinets[i] = new PlayerStorage(this, StorageType.getStorageTypeById(StorageType.HOUSE_WH_MIN + i));
		this.portalCooldownList = new PortalCooldownList(this);
		this.craftCooldowns = new Cooldowns();
		this.houseObjectCooldowns = new Cooldowns();
		this.toyPetList = new PetList(this);
		getController().setOwner(this);
		moveController = new PlayerMoveController(this);

		setGameStats(new PlayerGameStats(this));
		setLifeStats(new PlayerLifeStats(this));
	}

	public boolean isInPlayerMode(PlayerMode mode) {
		return PlayerActions.isInPlayerMode(this, mode);
	}

	public void setPlayerMode(PlayerMode mode, Object obj) {
		PlayerActions.setPlayerMode(this, mode, obj);
	}

	public void unsetPlayerMode(PlayerMode mode) {
		PlayerActions.unsetPlayerMode(this, mode);
	}

	@Override
	public PlayerMoveController getMoveController() {
		return (PlayerMoveController) super.getMoveController();
	}

	@Override
	protected final AggroList createAggroList() {
		return new PlayerAggroList(this);
	}

	public PlayerCommonData getCommonData() {
		return playerAccountData.getPlayerCommonData();
	}

	@Override
	public final String getName() {
		return getName(false);
	}

	public String getName(boolean displayCustomTag) {
		if (displayCustomTag && AdminConfig.NAME_TAGS.length > 0) {
			int index = playerAccount.getAccessLevel() - 1;
			if (index >= 0 && index < AdminConfig.NAME_TAGS.length)
				return String.format(AdminConfig.NAME_TAGS[index], getCommonData().getName());
		}
		return getCommonData().getName();
	}

	public PlayerAppearance getPlayerAppearance() {
		return playerAccountData.getAppearance();
	}

	public void setPlayerAppearance(PlayerAppearance playerAppearance) {
		playerAccountData.setAppearance(playerAppearance);
	}

	/**
	 * Set connection of this player.
	 * 
	 * @param clientConnection
	 */
	public void setClientConnection(AionConnection clientConnection) {
		this.clientConnection = clientConnection;
	}

	/**
	 * Get connection of this player.
	 * 
	 * @return AionConnection of this player.
	 */
	public AionConnection getClientConnection() {
		return clientConnection;
	}

	public Macros getMacros() {
		return macros;
	}

	public void setMacros(Macros macros) {
		this.macros = macros;
	}

	public PlayerSkillList getSkillList() {
		return skillList;
	}

	public void setSkillList(PlayerSkillList skillList) {
		this.skillList = skillList;
	}

	public Pet getPet() {
		return pet;
	}

	public void setPet(Pet pet) {
		this.pet = pet;
	}

	/**
	 * Gets this players Friend List
	 * 
	 * @return FriendList
	 */
	public FriendList getFriendList() {
		return friendList;
	}

	/**
	 * Is this player looking for a group
	 * 
	 * @return true or false
	 */
	public boolean isLookingForGroup() {
		return lookingForGroup;
	}

	/**
	 * Sets whether this player is looking for a group
	 * 
	 * @param lookingForGroup
	 */
	public void setLookingForGroup(boolean lookingForGroup) {
		this.lookingForGroup = lookingForGroup;
	}

	public boolean isInAttackMode() {
		return isInState(CreatureState.WEAPON_EQUIPPED);
	}

	public boolean isGatherRestricted() {
		return getGatherRestrictionDurationSeconds() > 0;
	}

	public void setGatherRestrictionExpirationTime(long millis) {
		gatherRestrictionMillis = millis;
	}

	public int getGatherRestrictionDurationSeconds() {
		if (gatherRestrictionMillis == 0)
			return 0;
		int durationSeconds = (int) ((gatherRestrictionMillis - System.currentTimeMillis()) / 1000);
		if (durationSeconds < 0)
			gatherRestrictionMillis = durationSeconds = 0;
		return durationSeconds;
	}

	/**
	 * @return The time when the client started its countdown before quitting the game, 0 if it never did
	 */
	public long getQuitCountdownStartMillis() {
		return quitCountdownStartMillis;
	}

	public void setQuitCountdownStartMillis(long quitCountdownStartMillis) {
		this.quitCountdownStartMillis = quitCountdownStartMillis;
	}

	/**
	 * Keeps the player from quitting the game for the next 10 seconds, after fighting or starting to craft.
	 */
	public void blockQuitting() {
		quitBlockedUntilMillis = System.currentTimeMillis() + 10000;
	}

	public void unblockQuitting() {
		quitBlockedUntilMillis = 0;
	}

	/**
	 * @return Milliseconds until the player may quit the game, 0 if they may quit now
	 */
	public long getMillisUntilQuittingAllowed() {
		return Math.max(0, quitBlockedUntilMillis - System.currentTimeMillis());
	}

	public String getCaptchaWord() {
		return captchaWord;
	}

	public void setCaptchaWord(String captchaWord) {
		this.captchaWord = captchaWord;
	}

	public byte[] getCaptchaImage() {
		return captchaImage;
	}

	public void setCaptchaImage(byte[] captchaImage) {
		this.captchaImage = captchaImage;
	}

	/**
	 * Sets this players friend list. <br />
	 * Remember to send the player the <tt>SM_FRIEND_LIST</tt> packet.
	 * 
	 * @param list
	 */
	public void setFriendList(FriendList list) {
		this.friendList = list;
	}

	public BlockList getBlockList() {
		return blockList;
	}

	public void setBlockList(BlockList list) {
		this.blockList = list;
	}

	public final PetList getPetList() {
		return toyPetList;
	}

	@Override
	public PlayerLifeStats getLifeStats() {
		return (PlayerLifeStats) super.getLifeStats();
	}

	@Override
	public PlayerGameStats getGameStats() {
		return (PlayerGameStats) super.getGameStats();
	}

	/**
	 * Gets the ResponseRequester for this player
	 * 
	 * @return ResponseRequester
	 */
	public ResponseRequester getResponseRequester() {
		return requester;
	}

	public boolean isOnline() {
		return getClientConnection() != null;
	}

	public int getQuestExpands() {
		return getCommonData().getQuestExpands();
	}

	public int getNpcExpands() {
		return getCommonData().getNpcExpands();
	}

	public int getItemExpands() {
		return getCommonData().getItemExpands();
	}

	public void setCubeLimit() {
		getInventory().setLimit(StorageType.CUBE.getLimit() + (getNpcExpands() + getQuestExpands() + getItemExpands()) * getInventory().getRowLength());
	}

	public PlayerClass getPlayerClass() {
		return getCommonData().getPlayerClass();
	}

	public Gender getGender() {
		return getCommonData().getGender();
	}

	/**
	 * Return PlayerController of this Player Object.
	 * 
	 * @return PlayerController.
	 */
	@Override
	public PlayerController getController() {
		return (PlayerController) super.getController();
	}

	@Override
	public byte getLevel() {
		return (byte) getCommonData().getLevel();
	}

	/**
	 * @return the inventory
	 */

	public Equipment getEquipment() {
		return equipment;
	}

	/**
	 * @return the player private store
	 */
	public PrivateStore getStore() {
		return store;
	}

	/**
	 * @param store
	 *          the store that needs to be set
	 */
	public void setStore(PrivateStore store) {
		this.store = store;
	}

	/**
	 * @return the questStatesList
	 */
	public QuestStateList getQuestStateList() {
		return questStateList;
	}

	/**
	 * @param questStateList
	 *          the QuestStateList to set
	 */
	public void setQuestStateList(QuestStateList questStateList) {
		this.questStateList = questStateList;
	}

	public RecipeList getRecipeList() {
		return recipeList;
	}

	public void setRecipeList(RecipeList recipeList) {
		this.recipeList = recipeList;
	}

	public Storage getStorage(int storageType) {
		if (storageType == StorageType.CUBE.getId())
			return inventory;

		if (storageType == StorageType.REGULAR_WAREHOUSE.getId())
			return regularWarehouse;

		if (storageType == StorageType.ACCOUNT_WAREHOUSE.getId())
			return playerAccount.getAccountWarehouse();

		if (storageType == StorageType.LEGION_WAREHOUSE.getId() && getLegion() != null)
			return new LegionStorageProxy(getLegion().getLegionWarehouse(), this);

		if (storageType >= StorageType.PET_BAG_MIN && storageType <= StorageType.PET_BAG_MAX)
			return petBags[storageType - StorageType.PET_BAG_MIN];

		if (storageType >= StorageType.HOUSE_WH_MIN && storageType <= StorageType.HOUSE_WH_MAX)
			return cabinets[storageType - StorageType.HOUSE_WH_MIN];

		return null;
	}

	public Storage[] getPetBags() {
		return petBags;
	}

	public Storage[] getCabinets() {
		return cabinets;
	}

	/**
	 * @return The lock that saves of this player's items take one after another, see InventoryDAO.store(Player).
	 */
	public Object getItemSaveLock() {
		return itemSaveLock;
	}

	public List<Item> getAllItems() {
		List<Item> items = new ArrayList<>();
		items.addAll(inventory.getItemsWithKinah());
		items.addAll(regularWarehouse.getItemsWithKinah());
		items.addAll(playerAccount.getAccountWarehouse().getItemsWithKinah());
		for (Storage petBag : petBags)
			items.addAll(petBag.getItemsWithKinah());
		for (Storage cabinet : cabinets)
			items.addAll(cabinet.getItemsWithKinah());
		items.addAll(getEquipment().getEquippedItems());
		return items;
	}

	public Storage getInventory() {
		return inventory;
	}

	/**
	 * @return the playerSettings
	 */
	public PlayerSettings getPlayerSettings() {
		return playerSettings;
	}

	/**
	 * @param playerSettings
	 *          the playerSettings to set
	 */
	public void setPlayerSettings(PlayerSettings playerSettings) {
		this.playerSettings = playerSettings;
	}

	public TitleList getTitleList() {
		return titleList;
	}

	public void setTitleList(TitleList titleList) {
		this.titleList = titleList;
		titleList.setOwner(this);
	}

	public PlayerGroup getPlayerGroup() {
		return playerGroup;
	}

	public void setPlayerGroup(PlayerGroup playerGroup) {
		this.playerGroup = playerGroup;
	}

	/**
	 * @return the abyssRank
	 */
	public AbyssRank getAbyssRank() {
		return abyssRank;
	}

	/**
	 * @param abyssRank
	 *          the abyssRank to set
	 */
	public void setAbyssRank(AbyssRank abyssRank) {
		this.abyssRank = abyssRank;
	}

	@Override
	public PlayerEffectController getEffectController() {
		return (PlayerEffectController) super.getEffectController();
	}

	/**
	 * Returns true if has valid LegionMember
	 */
	public boolean isLegionMember() {
		return legionMember != null;
	}

	/**
	 * @param legionMember
	 *          the legionMember to set
	 */
	public void setLegionMember(LegionMember legionMember) {
		this.legionMember = legionMember;
	}

	/**
	 * @return the legionMember
	 */
	public LegionMember getLegionMember() {
		return legionMember;
	}

	/**
	 * @return the legion
	 */
	public Legion getLegion() {
		return legionMember != null ? legionMember.getLegion() : null;
	}

	/**
	 * @return true if a player has a store opened
	 */
	public boolean hasStore() {
		return getStore() != null;
	}

	/**
	 * Removes legion from player
	 */
	public void resetLegionMember() {
		setLegionMember(null);
	}

	public boolean isInGroup() {
		return playerGroup != null;
	}

	/**
	 * @return The account name of this player.
	 */
	public String getAccountName() {
		return playerAccount.getName();
	}

	public int getWarehouseExpansions() {
		return getCommonData().getWhNpcExpands() + getCommonData().getWhBonusExpands();
	}

	public int getWhNpcExpands() {
		return getCommonData().getWhNpcExpands();
	}

	public int getWhBonusExpands() {
		return getCommonData().getWhBonusExpands();
	}

	public void setWarehouseLimit() {
		getWarehouse().setLimit(StorageType.REGULAR_WAREHOUSE.getLimit() + (getWarehouseExpansions() * getWarehouse().getRowLength()));
	}

	/**
	 * @return regularWarehouse
	 */
	public Storage getWarehouse() {
		return regularWarehouse;
	}

	/**
	 * 0: regular, 1: fly, 2: glide its bitset
	 */
	public int getFlyState() {
		return flyState;
	}

	public void setFlyState(FlyState flyState) {
		this.flyState |= flyState.getId();
	}

	public void unsetFlyState(FlyState flyState) {
		this.flyState &= ~flyState.getId();
	}

	public boolean isInFlyState(FlyState flyState) {
		return (this.flyState & flyState.getId()) == flyState.getId();
	}

	/**
	 * CreatureState is unreliable for players returns true if player is flying or gliding
	 * 
	 * @return boolean
	 */
	@Override
	public boolean isFlying() {
		return flyState != 0;
	}

	/**
	 * CreatureState is unreliable for players returns true if player is flying
	 * 
	 * @return boolean
	 */
	@Override
	public boolean isInFlyingState() {
		return isInFlyState(FlyState.FLYING);
	}

	public boolean isInGlidingState() {
		return isInFlyState(FlyState.GLIDING);
	}

	public boolean isTrading() {
		return ExchangeService.getInstance().isPlayerInExchange(this);
	}

	public boolean isInPrison() {
		return getPrisonDurationSeconds() > 0;
	}

	public void setPrisonEndTimeMillis(long prisonEndTimeMillis) {
		this.prisonEndTimeMillis = prisonEndTimeMillis;
	}

	public int getPrisonDurationSeconds() {
		if (prisonEndTimeMillis == 0)
			return 0;
		int durationSeconds = (int) ((prisonEndTimeMillis - System.currentTimeMillis()) / 1000);
		if (durationSeconds < 0)
			prisonEndTimeMillis = durationSeconds = 0;
		return durationSeconds;
	}

	@Override
	public boolean isInvulnerable() {
		return isInCustomState(CustomPlayerState.INVULNERABLE);
	}

	public void setMailbox(Mailbox mailbox) {
		this.mailbox = mailbox;
	}

	public Mailbox getMailbox() {
		return mailbox;
	}

	/**
	 * @return the flyController
	 */
	public FlyController getFlyController() {
		return flyController;
	}

	/**
	 * @param flyController
	 *          the flyController to set
	 */
	public void setFlyController(FlyController flyController) {
		this.flyController = flyController;
	}

	public void setInteractionTask(AbstractInteractionTask interactionTask) {
		this.interactionTask = interactionTask;
	}

	/**
	 * @return The gathering or crafting task the player is currently busy with, null if there is none.
	 */
	public AbstractInteractionTask getInteractionTask() {
		return interactionTask;
	}

	public void setFlightTeleportId(int flightTeleportId) {
		setFlightPath(new FlightPath(FlightPath.Type.FLIGHT_TRANSPORTER, flightTeleportId, 0));
	}

	public void setFlightPath(FlightPath flightPath) {
		this.flightPath = flightPath;
	}

	public boolean isUsingFlightPath(FlightPath.Type type) {
		return flightPath != null && flightPath.getType() == type && isInState(CreatureState.FLYING);
	}

	public boolean isUsingFlightTransporterOrWindstream() {
		return flightPath != null && isInState(CreatureState.FLYING);
	}

	public FlightPath getFlightPath() {
		return flightPath;
	}

	/**
	 * @return The path template of the flight transporter or windstream the player is currently flying along, null if there is none.
	 */
	public FlyPathEntry getFlightPathTemplate() {
		return isUsingFlightTransporterOrWindstream() ? DataManager.FLY_PATH.getPathTemplate(flightPath.getId() / 1000) : null;
	}

	/**
	 * @param accessLevel
	 * @return True if the player has the specified access level or higher
	 */
	public boolean hasAccess(byte accessLevel) {
		return playerAccount.getAccessLevel() >= accessLevel;
	}

	/**
	 * @return True if the player is a member of the server staff
	 */
	public boolean isStaff() {
		return playerAccount.getAccessLevel() > 0;
	}

	@Override
	public boolean isEnemy(Creature creature) {
		return creature.isEnemyFrom(this) || isEnemyFrom(creature);
	}

	@Override
	public boolean isEnemyFrom(Npc enemy) {
		return switch (enemy.getType(this)) {
			case AGGRESSIVE, ATTACKABLE -> true;
			default -> false;
		};
	}

	/**
	 * Player enemies:<br>
	 * - different race<br>
	 * - duel partner<br>
	 * - in pvp zone
	 * 
	 * @param enemy
	 * @return
	 */
	@Override
	public boolean isEnemyFrom(Player enemy) {
		return isEnemyFrom(enemy, this);
	}

	/**
	 * @param ownedCreature
	 *          this player or a creature it summoned, whose position decides whether PvP is allowed on this side
	 */
	public boolean isEnemyFrom(Player enemy, Creature ownedCreature) {
		if (equals(enemy))
			return false;
		if (isInCustomState(CustomPlayerState.ENEMY_OF_ALL_PLAYERS) || enemy.isInCustomState(CustomPlayerState.ENEMY_OF_ALL_PLAYERS)) {
			return !isInFfaTeamMode || !enemy.isInFfaTeamMode() || !isInSameTeam(enemy);
		}
		return ownedCreature.isInsidePvPZone() && enemy.isInsidePvPZone() && isPvPEnemyOf(enemy) || isDueling(enemy);
	}

	public boolean isAggroIconTo(Player enemy) {
		if (isInCustomState(CustomPlayerState.ENEMY_OF_ALL_PLAYERS) || enemy.isInCustomState(CustomPlayerState.ENEMY_OF_ALL_PLAYERS)) {
			return !isInFfaTeamMode || !enemy.isInFfaTeamMode() || !isInSameTeam(enemy);
		}
		return isHostileInPanesterra(enemy) || enemy.getRace() != getRace();
	}

	public void setInFfaTeamMode(boolean isInFfaTeamMode) {
		this.isInFfaTeamMode = isInFfaTeamMode;
	}

	public boolean isInFfaTeamMode() {
		return isInFfaTeamMode;
	}

	private boolean isHostileInPanesterra(Player enemy) {
		if (panesterraFaction != null && WorldMapType.isPanesterraMap(getWorldId())) {
			return panesterraFaction != enemy.getPanesterraFaction();
		}
		return false;
	}

	/**
	 * @return True, if the relation between both players allows PvP. Their positions are not part of the answer.
	 */
	public boolean isPvPEnemyOf(Player enemy) {
		if (equals(enemy))
			return false;
		if (enemy.getRace() != getRace() || isHostileInPanesterra(enemy))
			return true;
		int worldId = enemy.getWorldId();
		if (worldId == 110010000 || worldId == 120010000 || isInInstance())
			return isInsideZoneType(ZoneType.PVP) && enemy.isInsideZoneType(ZoneType.PVP) && !isInSameTeam(enemy);
		return false;
	}

	public boolean isDueling(Creature creature) {
		return creature.getMaster() instanceof Player master && DuelService.getInstance().isDueling(master, this);
	}

	public boolean isInSameTeam(Player player) {
		int teamId = getCurrentTeamId();
		return teamId != 0 && teamId == player.getCurrentTeamId();
	}

	@Override
	public boolean ignoresInvisibilityOf(Creature target) {
		return super.ignoresInvisibilityOf(target) || target instanceof Kisk kisk && kisk.isOwnerOrTeamMember(this);
	}

	@Override
	public TribeClass getTribe() {
		TribeClass transformTribe = getTransformModel().getTribe();
		if (transformTribe != null) {
			return transformTribe;
		}
		return getRace() == Race.ELYOS ? TribeClass.PC : TribeClass.PC_DARK;
	}

	@Override
	public TribeClass getBaseTribe() {
		TribeClass transformTribe = getTransformModel().getTribe();
		if (transformTribe != null) {
			return DataManager.TRIBE_RELATIONS_DATA.getBaseTribe(transformTribe);
		}
		return getTribe();
	}

	public Summon getSummon() {
		return summon;
	}

	public void setSummon(Summon summon) {
		this.summon = summon;
	}

	public Creature getSummonOrMercenary(int objectId) {
		if (summon != null && summon.getObjectId() == objectId)
			return summon;
		if (getKnownList().getObject(objectId) instanceof Npc npc && npc.getCreatorId() == getObjectId() && npc.getNpcTemplateType() == NpcTemplateType.MERCENARY)
			return npc;
		return null;
	}

	/**
	 * @param newKisk
	 *          kisk to bind to (null if unbinding)
	 */
	public void setKisk(Kisk newKisk) {
		this.kisk = newKisk;
	}

	public Kisk getKisk() {
		return kisk;
	}

	public boolean hasCooldown(Item item) {
		ItemUseLimits limits = item.getItemTemplate().getUseLimits();
		if (limits == null)
			return false;

		long reuseTime = getItemReuseTime(limits.getDelayId());
		if (reuseTime == 0)
			return false;

		if (reuseTime <= System.currentTimeMillis()) {
			itemCoolDowns.remove(limits.getDelayId());
			return false;
		}
		return true;
	}

	public void startCooldown(Item item) {
		ItemUseLimits limits = item.getItemTemplate().getUseLimits();
		if (limits == null || limits.getDelayTime() <= 0)
			return;

		addItemCoolDown(limits.getDelayId(), System.currentTimeMillis() + limits.getDelayTime(), limits.getDelayTime() / 1000);
	}

	public int getItemUseDelay(int useDelayMillis) {
		return isInCustomState(CustomPlayerState.NO_ITEM_USE_GAUGE_MODE) ? 0 : useDelayMillis;
	}

	public long getItemReuseTime(int delayId) {
		ItemCooldown cd = itemCoolDowns.get(delayId);
		return cd == null ? 0 : cd.getReuseTime();
	}

	public Map<Integer, ItemCooldown> getItemCoolDowns() {
		return itemCoolDowns;
	}

	public void addItemCoolDown(int delayId, long time, int useDelay) {
		if (!isInCustomState(CustomPlayerState.NO_ITEM_COOLDOWN_MODE))
			itemCoolDowns.put(delayId, new ItemCooldown(time, useDelay));
	}

	public void removeItemCoolDown(int delayId) {
		itemCoolDowns.remove(delayId);
	}

	public void setPlayerResActivate(boolean isActivated) {
		this.isResByPlayer = isActivated;
	}

	public boolean getResStatus() {
		return isResByPlayer;
	}

	public int getResurrectionSkill() {
		return resurrectionSkill;
	}

	public void setResurrectionSkill(int resurrectionSkill) {
		this.resurrectionSkill = resurrectionSkill;
	}

	public void setIsFlyingBeforeDeath(boolean isActivated) {
		this.isFlyingBeforeDeath = isActivated;
	}

	public boolean getIsFlyingBeforeDeath() {
		return isFlyingBeforeDeath;
	}

	public PlayerAlliance getPlayerAlliance() {
		return playerAllianceGroup != null ? playerAllianceGroup.getAlliance() : null;
	}

	public PlayerAllianceGroup getPlayerAllianceGroup() {
		return playerAllianceGroup;
	}

	public boolean isInAlliance() {
		return playerAllianceGroup != null;
	}

	public void setPlayerAllianceGroup(PlayerAllianceGroup playerAllianceGroup) {
		this.playerAllianceGroup = playerAllianceGroup;
	}

	public final boolean isInLeague() {
		return isInAlliance() && getPlayerAlliance().isInLeague();
	}

	public final boolean isInTeam() {
		return isInGroup() || isInAlliance();
	}

	/**
	 * @return current {@link PlayerGroup}, {@link PlayerAlliance} or null
	 */
	public final TemporaryPlayerTeam<? extends TeamMember<Player>> getCurrentTeam() {
		return isInGroup() ? getPlayerGroup() : getPlayerAlliance();
	}

	/**
	 * @return current {@link PlayerGroup}, {@link PlayerAllianceGroup} or null
	 */
	public final TemporaryPlayerTeam<? extends TeamMember<Player>> getCurrentGroup() {
		return isInGroup() ? getPlayerGroup() : getPlayerAllianceGroup();
	}

	/**
	 * @return current team id, 0 if not in a team
	 */
	public final int getCurrentTeamId() {
		TemporaryPlayerTeam<? extends TeamMember<Player>> team = getCurrentTeam();
		return team == null ? 0 : team.getTeamId();
	}

	public PortalCooldownList getPortalCooldownList() {
		return portalCooldownList;
	}

	public Cooldowns getCraftCooldowns() {
		return craftCooldowns;
	}

	public Cooldowns getHouseObjectCooldowns() {
		return houseObjectCooldowns;
	}

	public Npc getPostman() {
		return postman;
	}

	public void setPostman(Npc postman) {
		this.postman = postman;
	}

	/**
	 * @return The NPC or house postbox at which the player opened the warehouse, legion warehouse or mailbox window, if it's still open.
	 */
	public VisibleObject getStorageManager(StorageType storageType) {
		return storageManager != null && storageManager.matches(storageType) ? getKnownList().getObject(storageManager.objectId()) : null;
	}

	public void unsetStorageManager(VisibleObject object) {
		if (storageManager != null && storageManager.objectId() == object.getObjectId())
			storageManager = null;
	}

	public void setStorageManager(StorageType storageType, VisibleObject manager) {
		this.storageManager = new StorageManager(storageType, manager.getObjectId());
	}

	public PlayerAccountData getAccountData() {
		return playerAccountData;
	}

	public Account getAccount() {
		return playerAccount;
	}

	public Timestamp getCreationDate() {
		return playerAccountData.getCreationDate();
	}

	/**
	 * Quest completion
	 * 
	 * @param questId
	 * @return
	 */
	public boolean isCompleteQuest(int questId) {
		QuestState qs = getQuestStateList().getQuestState(questId);
		return qs != null && qs.getStatus() == QuestStatus.COMPLETE;
	}

	public long getNextSkillUse() {
		return nextSkillUse;
	}

	public void setNextSkillUse(long nextSkillUse) {
		this.nextSkillUse = nextSkillUse;
	}

	/**
	 * @return The trail of events the motion gates check, created on first use so players who never fight do not pay for it
	 */
	public synchronized MotionAuditTrail getMotionAuditTrail() {
		if (motionAuditTrail == null)
			motionAuditTrail = new MotionAuditTrail();
		return motionAuditTrail;
	}

	/**
	 * @return The trail of events the motion gates check, or null if it was never needed
	 */
	public synchronized MotionAuditTrail findMotionAuditTrail() {
		return motionAuditTrail;
	}

	/**
	 * Holds both the next skill and the next auto attack until the given time, unless they are held longer already.
	 */
	public void holdActionsUntil(long timeMillis) {
		nextSkillUse = Math.max(nextSkillUse, timeMillis);
		nextAttackUse = Math.max(nextAttackUse, timeMillis);
	}

	public long getNextAttackUse() {
		return nextAttackUse;
	}

	public void setNextAttackUse(long nextAttackUse) {
		this.nextAttackUse = nextAttackUse;
	}

	@Override
	public void setCasting(Skill castingSkill) {
		Skill lastSkill = getCastingSkill();
		super.setCasting(castingSkill);
		if (lastSkill != null)
			this.lastSkill = lastSkill.getSkillTemplate();
	}

	public SkillTemplate getLastSkill() {
		return lastSkill;
	}

	public boolean isHitTimeBoosted() {
		return isHitTimeBoosted(System.currentTimeMillis());
	}

	public boolean isHitTimeBoosted(long timeMillis) {
		return timeMillis <= hitTimeBoostExpireTimeMillis;
	}

	/**
	 * @return True if the client may still have played the boosting animation when it sent a cast the server received at the given time. The client
	 *         starts the animation once SM_CASTSPELL_RESULT reaches it and the cast takes as long again to arrive, so a cast may arrive up to a round
	 *         trip after the window closed on the server.
	 */
	public boolean isHitTimeBoostedOnClient(long receivedMillis) {
		return isHitTimeBoosted(receivedMillis - getRoundTripToleranceMillis());
	}

	/**
	 * @return How much later than on the server a client action timed by a server packet may arrive: the measured round trip plus four times its
	 *         deviation, the bound the kernel itself waits for an acknowledgement, at most {@link #HIT_TIME_BOOST_MAX_ROUND_TRIP_TOLERANCE_MILLIS},
	 *         which also applies when the connection cannot be measured. A fixed allowance would hand every player on a fast connection the
	 *         difference as a window for claiming the boosted hit time after it ended.
	 */
	public int getRoundTripToleranceMillis() {
		AionConnection connection = getClientConnection();
		int roundTripMillis = connection == null ? -1 : connection.getRoundTripMillis();
		if (roundTripMillis < 0)
			return HIT_TIME_BOOST_MAX_ROUND_TRIP_TOLERANCE_MILLIS;
		return Math.min(roundTripMillis + 4 * connection.getRoundTripDeviationMillis(), HIT_TIME_BOOST_MAX_ROUND_TRIP_TOLERANCE_MILLIS);
	}

	public float getHitTimeBoostCastSpeed() {
		return hitTimeBoostCastSpeed;
	}

	public void setHitTimeBoost(long expireTimeMillis, float castSpeed) {
		hitTimeBoostExpireTimeMillis = expireTimeMillis;
		hitTimeBoostCastSpeed = castSpeed;
	}

	/**
	 * chain skills
	 */
	public ChainSkills getChainSkills() {
		if (chainSkills == null)
			chainSkills = new ChainSkills();
		return chainSkills;
	}

	public void setLastCounterSkill(AttackStatus status) {
		AttackStatus result = AttackStatus.getBaseStatus(status);

		switch (result) {
			case DODGE:
			case PARRY:
			case BLOCK:
			case RESIST:
				lastCounterSkill.put(result, System.currentTimeMillis());
				break;
		}
	}

	public long getLastCounterSkill(AttackStatus status) {
		if (lastCounterSkill.get(status) == null)
			return 0;

		return lastCounterSkill.get(status);
	}

	/**
	 * @return the Resurrection Positional State
	 */
	public boolean isInResPostState() {
		return isInResurrectPosState;
	}

	/**
	 * @param value
	 *          Resurrection Positional State to set
	 */
	public void setResPosState(boolean value) {
		this.isInResurrectPosState = value;
	}

	/**
	 * @param value
	 *          Resurrection Positional X value to set
	 */
	public void setResPosX(float value) {
		this.resPosX = value;
	}

	/**
	 * @return the Resurrection Positional X value
	 */
	public float getResPosX() {
		return resPosX;
	}

	/**
	 * @param value
	 *          Resurrection Positional Y value to set
	 */
	public void setResPosY(float value) {
		this.resPosY = value;
	}

	/**
	 * @return the Resurrection Positional Y value
	 */
	public float getResPosY() {
		return resPosY;
	}

	/**
	 * @param value
	 *          Resurrection Positional Z value to set
	 */
	public void setResPosZ(float value) {
		this.resPosZ = value;
	}

	/**
	 * @return the Resurrection Positional Z value
	 */
	public float getResPosZ() {
		return resPosZ;
	}

	public boolean isInSiegeWorld() {
		return switch (getWorldId()) {
			case 210050000, 220070000, 400010000 -> true;
			default -> false;
		};
	}

	public boolean hasPermission(byte perm) {
		return playerAccount.getMembership() >= perm;
	}

	/**
	 * @return Returns the emotions.
	 */
	public EmotionList getEmotions() {
		return emotions;
	}

	/**
	 * @param emotions
	 *          The emotions to set.
	 */
	public void setEmotions(EmotionList emotions) {
		this.emotions = emotions;
	}

	public BindPointPosition getBindPoint() {
		return bindPoint;
	}

	public void setBindPoint(BindPointPosition bindPoint) {
		this.bindPoint = bindPoint;
	}

	public int speedHackCounter;
	public int abnormalHackCounter;

	@Override
	public ItemAttackType getAttackType() {
		Item weapon = getEquipment().getMainHandWeapon();
		if (weapon != null)
			return weapon.getItemTemplate().getAttackType();
		return ItemAttackType.PHYSICAL;
	}

	public void resetAbyssRankListUpdated() {
		this.abyssRankListUpdateMask = 0;
	}

	public void setAbyssRankListUpdated(AbyssRankUpdateType type) {
		this.abyssRankListUpdateMask |= type.value();
	}

	public boolean isAbyssRankListUpdated(AbyssRankUpdateType type) {
		return (abyssRankListUpdateMask & type.value()) == type.value();
	}

	public void addSalvationPoints(long points) {
		getCommonData().addSalvationPoints(points);
		PacketSendUtility.sendPacket(this, new SM_STATS_INFO(this));
	}

	@Override
	public boolean isPvpTarget(Creature creature) {
		return creature.getMaster() instanceof Player;
	}

	public boolean isTargetingNpcWithFunctionNearby(int objectId, int... dialogActionIds) {
		return getTarget() instanceof Npc npc && npc.getObjectId() == objectId && PositionUtil.isInTalkRange(this, npc)
			&& Arrays.stream(dialogActionIds).anyMatch(id -> npc.getObjectTemplate().supportsAction(id));
	}

	/**
	 * @return the motions
	 */
	public MotionList getMotions() {
		return motions;
	}

	/**
	 * @param motions
	 *          the motions to set
	 */
	public void setMotions(MotionList motions) {
		this.motions = motions;
	}

	/**
	 * @return the npcFactions
	 */
	public NpcFactions getNpcFactions() {
		return npcFactions;
	}

	/**
	 * @param npcFactions
	 *          the npcFactions to set
	 */
	public void setNpcFactions(NpcFactions npcFactions) {
		this.npcFactions = npcFactions;
	}

	/**
	 * @return the flyReuseTime
	 */
	public long getFlyReuseTime() {
		return flyReuseTime;
	}

	/**
	 * @param flyReuseTime
	 *          the flyReuseTime to set
	 */
	public void setFlyReuseTime(long flyReuseTime) {
		this.flyReuseTime = flyReuseTime;
	}

	/**
	 * Stone Use Order determined by highest inventory slot. :( If player has two types, wrong one might be used.
	 *
	 * @return selfRezItem
	 */
	public Item getSelfRezStone() {
		Item item;
		item = getReviveStone(161001001);
		if (item == null)
			item = getReviveStone(161000003);
		if (item == null)
			item = getReviveStone(161000004);
		if (item == null)
			item = getReviveStone(161000001);
		return item;
	}

	/**
	 * @return stoneItem or null
	 */
	private Item getReviveStone(int stoneId) {
		Item item = getInventory().getFirstItemByItemId(stoneId);
		if (item != null && hasCooldown(item))
			item = null;
		return item;
	}

	/**
	 * Need to find how an item is determined as able to self-rez.
	 * 
	 * @return boolean can self rez with item
	 */
	public boolean haveSelfRezItem() {
		return (getSelfRezStone() != null);
	}

	public void unsetResPosState() {
		if (isInResPostState()) {
			setResPosState(false);
			setResPosX(0);
			setResPosY(0);
			setResPosZ(0);
		}
	}

	public boolean isAscensionMorphed() {
		return ascensionMorphed;
	}

	public void setAscensionMorphed(boolean ascensionMorphed) {
		if (this.ascensionMorphed == ascensionMorphed)
			return;
		this.ascensionMorphed = ascensionMorphed;
		PacketSendUtility.sendPacket(this, new SM_ASCENSION_MORPH(ascensionMorphed));
	}

	public boolean isLooting() {
		return lootingNpcOid != 0;
	}

	public void setLootingNpcOid(int lootingNpcOid) {
		this.lootingNpcOid = lootingNpcOid;
	}

	public int getLootingNpcOid() {
		return lootingNpcOid;
	}

	public final boolean isMentor() {
		return isMentor;
	}

	public final void setMentor(boolean isMentor) {
		this.isMentor = isMentor;
	}

	@Override
	public Race getRace() {
		return getCommonData().getRace();
	}

	public Race getOppositeRace() {
		return getRace() == Race.ELYOS ? Race.ASMODIANS : Race.ELYOS;
	}

	@Override
	public int getSkillCooldown(SkillTemplate template) {
		return isInCustomState(CustomPlayerState.NO_SKILL_COOLDOWN_MODE) ? 0 : template.getCooldown();
	}

	public void setLastMessageTime() {
		if ((System.currentTimeMillis() - lastMsgTime) / 1000 < SecurityConfig.FLOOD_DELAY)
			floodMsgCount++;
		else
			floodMsgCount = 0;
		lastMsgTime = System.currentTimeMillis();
	}

	public int floodMsgCount() {
		return floodMsgCount;
	}

	public void setRebirthEffect(RebirthEffect rebirthEffect) {
		this.rebirthEffect = rebirthEffect;
	}

	public RebirthEffect getRebirthEffect() {
		return rebirthEffect;
	}

	public boolean canUseRebirthRevive() {
		return rebirthEffect != null || hasAccess(AdminConfig.AUTO_RES);
	}

	public byte getPortAnimationId() {
		return portAnimation;
	}

	public void setPortAnimation(ArrivalAnimation portAnimation) {
		this.portAnimation = portAnimation.getId();
	}

	@Override
	public boolean isSkillDisabled(SkillTemplate template) {
		ChainCondition cond = template.getChainCondition();
		if (cond != null && cond.getAllowedActivations() > 1 && getChainSkills().canRepeat(cond.getCategory(), cond.getAllowedActivations(), cond.getActivationWindow()))
			return false; // exception for multicast
		if (super.isSkillDisabled(template)) {
			PacketSendUtility.sendPacket(this, SM_SYSTEM_MESSAGE.STR_SKILL_NOT_READY());
			return true;
		}
		return false;
	}

	public List<House> getHouses() {
		if (houses == null)
			resetHouses();
		return houses;
	}

	public void resetHouses() {
		houses = HousingService.getInstance().findPlayerHouses(getObjectId());
	}

	public House getActiveHouse() {
		for (House house : getHouses())
			if (!house.isInactive())
				return house;

		return null;
	}

	public float[] getBattleReturnCoords() {
		return battleReturnCoords;
	}

	public void setBattleReturnCoords(int mapId, float[] coords) {
		this.battleReturnMap = mapId;
		this.battleReturnCoords = coords;
	}

	public int getBattleReturnMap() {
		return battleReturnMap;
	}

	public boolean isInSprintMode() {
		return isInSprintMode;
	}

	public void setSprintMode(boolean isInSprintMode) {
		this.isInSprintMode = isInSprintMode;
	}

	public void addRideObserver(ActionObserver observer) {
		if (rideObservers == null)
			rideObservers = new ArrayList<>();

		synchronized (rideObservers) {
			rideObservers.add(observer);
		}
	}

	public List<ActionObserver> getRideObservers() {
		return rideObservers;
	}

	@Override
	public void setPosition(WorldPosition position) {
		super.setPosition(position);
		getMoveController().resetLastPositionFromClient(); // if we don't reset it, material collision handlers (such as shields) affect you on teleport
		getMoveController().resetFalling();
		getCommonData().setMapId(position.getMapId());
		getCommonData().setInstanceId(position.getInstanceId());
		getCommonData().setXYZH(position.getX(), position.getY(), position.getZ(), position.getHeading());
		getCommonData().setWorldOwnerId(position.getMapRegion() == null ? 0 : position.getWorldMapInstance().getOwnerId());
	}

	public int getRobotId() {
		return robotId;
	}

	public void setRobotId(int robotId) {
		this.robotId = robotId;
	}

	public boolean isInRobotMode() {
		return robotId != 0;
	}

	@Override
	public boolean canPerformMove() {
		// player cannot move is transformed
		if (getTransformModel().cantMove())
			return false;

		return super.canPerformMove();
	}

	@Override
	public String toString() {
		return "Player [id=" + getObjectId() + ", name=" + getName() + "]";
	}

	public void setCustomState(CustomPlayerState state) {
		customStates.getAndUpdate(states -> states | state.getMask());
	}

	public void unsetCustomState(CustomPlayerState state) {
		customStates.getAndUpdate(states -> states & ~state.getMask());
	}

	public boolean isInCustomState(CustomPlayerState state) {
		return (customStates.get() & state.getMask()) == state.getMask();
	}

	public PanesterraFaction getPanesterraFaction() {
		return panesterraFaction;
	}

	public void setPanesterraFaction(PanesterraFaction panesterraFaction) {
		this.panesterraFaction = panesterraFaction;
	}
}
