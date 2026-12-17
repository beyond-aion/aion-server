package instance.pvp;

import java.util.List;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.instance.handlers.InstanceID;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.instance.InstanceProgressionType;
import com.aionemu.gameserver.model.instance.instancescore.PvpInstanceScore;
import com.aionemu.gameserver.model.instance.playerreward.PvpInstancePlayerReward;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.WorldMapInstance;
import com.aionemu.gameserver.world.WorldPosition;
import com.aionemu.gameserver.world.geo.GeoService;
import com.aionemu.gameserver.world.zone.ZoneInstance;

/**
 * Morale Boost is applied to re-spawning players which are a part of the losing side (ID: 10)
 *
 * @author xTz, Estrayl
 */
@InstanceID(301120000)
public class KamarBattlefieldInstance extends BasicPvpInstance {

	private static final int MAX_PLAYERS_PER_FACTION = 12;
	private static final int GENERAL_ID = 233321; // 233321-233323, one per spot
	private static final int OFFICER_ID = 233324; // 233324-233326, one per spot
	
	private static final List<WorldPosition> generalsPos = List.of(
		new WorldPosition(301120000, 1437.7f, 1368.7f, 600.8967f, (byte) 40),
		new WorldPosition(301120000, 1172.2f, 1445, 586.55f, (byte) 35),
		new WorldPosition(301120000, 1428.67f, 1617.67f, 599.9493f, (byte) 70));
	
	private static final List<List<WorldPosition>> generalGuardsPos = List.of(
		List.of(new WorldPosition(301120000, 1442.18f, 1370.7f, 600.6902f, (byte) 40), new WorldPosition(301120000, 1434.45f, 1365.7f, 600.70776f, (byte) 40)),
		List.of(new WorldPosition(301120000, 1178.58f, 1445.6f, 586.5563f, (byte) 35), new WorldPosition(301120000, 1166.8f, 1442.0f, 586.5563f, (byte) 35)),
		List.of(new WorldPosition(301120000, 1427.12f, 1621.19f, 599.9493f, (byte) 70), new WorldPosition(301120000, 1431.09f, 1613.77f, 599.9493f, (byte) 70)));
	
	private static final List<WorldPosition> garnonPos = List.of(
		new WorldPosition(301120000, 1138.4039f, 1619.2574f, 598.43506f, (byte) 53),
		new WorldPosition(301120000, 1184.5309f, 1408.2471f, 586.6199f, (byte) 6),
		new WorldPosition(301120000, 1241.9187f, 1557.2854f, 585.2431f, (byte) 46),
		new WorldPosition(301120000, 1270.4377f, 1455.0625f, 595.2903f, (byte) 13),
		new WorldPosition(301120000, 1325.634f, 1326.134f, 596.4888f, (byte) 106),
		new WorldPosition(301120000, 1388.62f, 1355.16f, 598.6f, (byte) 100),
		new WorldPosition(301120000, 1346.7902f, 1717.1029f, 598.43396f, (byte) 30),
		new WorldPosition(301120000, 1410.7446f, 1579.752f, 595.7288f, (byte) 93),
		new WorldPosition(301120000, 1455.881f, 1392.8229f, 598.5873f, (byte) 10),
		new WorldPosition(301120000, 1540.113f, 1395.6737f, 596.625f, (byte) 105));
	
	// retail SPG_IDKamar_Chief_Nmd_65_Ae_2-11, all three spots of a camp share z and heading
	private static final List<ChiefCamp> chiefCamps = List.of(
		new ChiefCamp(1334.0114f, 1237.4247f, 1335.7173f, 1233.1066f, 1329.3346f, 1236.5577f, 596.2255f, (byte) 20),
		new ChiefCamp(1393.2455f, 1302.4248f, 1397.8699f, 1301.3114f, 1393.4467f, 1307.0634f, 596.2255f, (byte) 72),
		new ChiefCamp(1209.9454f, 1518.4138f, 1207.8143f, 1514.1614f, 1214.4181f, 1517.1681f, 586.6911f, (byte) 38),
		new ChiefCamp(1362.5115f, 1654.1332f, 1366.7655f, 1652.0050f, 1363.7541f, 1658.6067f, 586.6911f, (byte) 68),
		new ChiefCamp(1254.6293f, 1428.2878f, 1250.0530f, 1429.0720f, 1256.3166f, 1432.7351f, 605.9706f, (byte) 100),
		new ChiefCamp(1445.7344f, 1563.0338f, 1441.1581f, 1563.8180f, 1447.4218f, 1567.4811f, 605.9706f, (byte) 100),
		new ChiefCamp(1566.5681f, 1395.7201f, 1566.8289f, 1390.9706f, 1571.0693f, 1396.8588f, 599.3597f, (byte) 47),
		new ChiefCamp(1553.5619f, 1458.5618f, 1558.3099f, 1458.2749f, 1552.9481f, 1463.1639f, 599.3597f, (byte) 77),
		new ChiefCamp(1152.9597f, 1662.6075f, 1148.4760f, 1663.8127f, 1155.0522f, 1666.8793f, 602.8521f, (byte) 100),
		new ChiefCamp(1305.1642f, 1733.5698f, 1300.6804f, 1734.7750f, 1307.2567f, 1737.8416f, 602.8521f, (byte) 100));
	private byte timeInMin = -1;

	public KamarBattlefieldInstance(WorldMapInstance instance) {
		super(instance);
	}

	// base class already ran the 1 min PREPARING phase, retail starts the battle at 3 min
	@Override
	protected void onStart() {
		instance.getPlayersInside().forEach(this::portToStartPosition); // split groups
		updateProgress(InstanceProgressionType.START_PROGRESS);
		openFirstDoors();

		WorldPosition pos = Rnd.get(garnonPos);
		spawn(801903, pos.getX(), pos.getY(), pos.getZ(), pos.getHeading());
		tasks.add(ThreadPoolManager.getInstance().scheduleAtFixedRate(this::onTimeProgressed, 0, 60000));
		tasks.add(ThreadPoolManager.getInstance().schedule(() -> onStop(false), getBattleDuration()));
	}

	@Override
	protected int getBattleDuration() {
		return 1800000;
	}

	@Override
	protected int getBaseScore() {
		return 3600;
	}

	@Override
	protected int getPlayerKillPoints(Player killer, Player victim) {
		Race leadingRace = instanceScore.getRaceWithHighestPoints();
		if (getElapsedBattleTime() < 600000 || leadingRace == Race.NONE)
			return 150;
		// Comeback rule
		return killer.getRace() == leadingRace ? 100 : 300;
	}

	private void onTimeProgressed() {
		switch (++timeInMin) {
			case 5:
				spawn(802016, 1440.3145f, 1227.4073f, 587.36328f, (byte) 0, 223);
				spawn(802017, 1109.5887f, 1532.7554f, 586.6358f, (byte) 0, 221);
				spawn(802018, 1213.4902f, 1363.4617f, 613.93866f, (byte) 0, 225);
				spawn(802019, 1527.215f, 1561.5153f, 613.47742f, (byte) 0, 224);
				sendMsg(SM_SYSTEM_MESSAGE.STR_MSG_IDKamar_StartTeleporter_Spawn());
				break;
			case 10:
				spawn(801772, 1353.1956f, 1413.8037f, 598.75f, (byte) 0);
				spawn(801772, 1356.0574f, 1479.6165f, 594.15155f, (byte) 0);
				spawn(801772, 1371.584f, 1550.1755f, 595.375f, (byte) 0);
				sendMsg(SM_SYSTEM_MESSAGE.STR_MSG_IDKamar_YunSupply_Spawn());
				break;
			case 12:
				spawnAndSetRespawn(701808, 1285.834f, 1489.1963f, 595.66486f, (byte) 0, 180);
				spawnAndSetRespawn(701912, 1414.2816f, 1463.925f, 598.7676f, (byte) 0, 180);
				sendMsg(SM_SYSTEM_MESSAGE.STR_MSG_IDKamar_SeigeWeapon_Spawn());
				break;
			case 14:
				spawn(801962, 1325.73f, 1521.42f, 700.0f, (byte) 15);
				sendMsg(SM_SYSTEM_MESSAGE.STR_MSG_IDKamar_Dreadgion_Spawn());
				break;
			case 15:
				spawn(232847, 1221.6609f, 1563.3887f, 585.343f, (byte) 30);
				spawn(232847, 1312.6637f, 1426.5917f, 596.912f, (byte) 0);
				spawn(232847, 1421.0524f, 1503.8083f, 597.0f, (byte) 0);
				spawn(232847, 1347.8895f, 1278.5276f, 593.75f, (byte) 0);
				spawn(232848, 1318.0083f, 1423.2358f, 596.912f, (byte) 0);
				spawn(232848, 1352.3656f, 1281.6598f, 593.75f, (byte) 0);
				spawn(232848, 1415.9098f, 1507.7222f, 597.0f, (byte) 0);
				spawn(232848, 1226.0847f, 1566.771f, 585.25f, (byte) 53);
				spawn(232849, 1328.4695f, 1667.7284f, 598.75f, (byte) 0);
				spawn(232849, 1316.2865f, 1526.8649f, 594.4299f, (byte) 100);
				spawn(232849, 1168.7726f, 1606.4891f, 598.7017f, (byte) 0);
				spawn(232850, 1134.1378f, 1498.5004f, 585.3203f, (byte) 15);
				spawn(232850, 1529.4595f, 1402.4359f, 597.5f, (byte) 20);
				spawn(232850, 1322.879f, 1531.0671f, 594.4299f, (byte) 100);
				spawn(232851, 1531.8644f, 1454.7493f, 596.7186f, (byte) 80);
				spawn(232851, 1321.8517f, 1525.4725f, 594.4299f, (byte) 100);
				spawn(232851, 1133.2808f, 1504.6725f, 585.22835f, (byte) 116);
				spawn(233261, 1357.5049f, 1434.2639f, 598.875f, (byte) 88);
				spawn(233261, 1375.0513f, 1531.0963f, 597.12115f, (byte) 16);
				sendMsg(SM_SYSTEM_MESSAGE.STR_MSG_IDKamar_DrakanH_Spawn());
				break;
			case 18:
				// retail: General (C1-C3) and his deputy (C1-C3) each occupy a different one of the three spots
				int generalSpot = Rnd.nextInt(generalsPos.size());
				int officerSpot = (generalSpot + 1 + Rnd.nextInt(generalsPos.size() - 1)) % generalsPos.size();
				spawnDrakanCommander(GENERAL_ID + generalSpot, generalSpot);
				spawnDrakanCommander(OFFICER_ID + officerSpot, officerSpot);
				sendMsg(SM_SYSTEM_MESSAGE.STR_MSG_IDKamar_DrakanGeneral_Spawn());
				break;
			case 25:
				spawn(233329, 1250.54f, 1646.07f, 584.9f, (byte) 100); // Crispin,
				spawn(232859, 1246.65f, 1645.06f, 584.9f, (byte) 100);
				spawn(232859, 1253.43f, 1649.13f, 584.9f, (byte) 100);
				spawn(233328, 1388.45f, 1438.7f, 600, (byte) 40); // Tepes
				spawn(232860, 1394, 1440.34f, 600, (byte) 40);
				spawn(232860, 1385.74f, 1435.5f, 600, (byte) 40);
				sendMsg(SM_SYSTEM_MESSAGE.STR_MSG_IDKamar_LightDarkGeneral_Spawn());
				break;
		}
	}

	private void spawnDrakanCommander(int npcId, int spot) {
		WorldPosition pos = generalsPos.get(spot);
		spawn(npcId, pos.getX(), pos.getY(), pos.getZ(), pos.getHeading());
		for (WorldPosition guardPos : generalGuardsPos.get(spot))
			spawn(232846, guardPos.getX(), guardPos.getY(), guardPos.getZ(), guardPos.getHeading());
	}

	private boolean isDrakanGeneral(Npc npc) {
		return npc.getNpcId() >= GENERAL_ID && npc.getNpcId() < GENERAL_ID + generalsPos.size();
	}

	@Override
	protected void setAndDistributeRewards(Player player, PvpInstancePlayerReward reward, Race winningRace, boolean isBossKilled) {
		int scorePoints = instanceScore.getPointsByRace(reward.getRace());
		if (reward.getRace() == winningRace) {
			reward.setBaseAp(instanceScore.getWinnerApReward() + (isBossKilled ? 3850 : 0));
			reward.setBonusAp(2 * scorePoints / MAX_PLAYERS_PER_FACTION);
			reward.setBaseGp(50);
			reward.setReward1(188052670, 1, 0); // Kamar Victory Box
			if (isBossKilled && Rnd.chance() < 5)
				reward.setReward2(188950020, 1, 0); // CUSTOM: Special Courier Pass (Abyss Mythic/Lv. 61-65)
		} else {
			reward.setBaseAp(instanceScore.getLoserApReward());
			reward.setBonusAp(scorePoints / MAX_PLAYERS_PER_FACTION);
			reward.setBaseGp(10);
			if (winningRace == Race.NONE)
				reward.setBaseAp(instanceScore.getDrawApReward()); // Base AP are overridden in a draw case
		}
		reward.setReward3(186000236, 1); // Blood Mark for win, draw and loss
		distributeRewards(player, reward);
	}

	@Override
	protected void updatePoints(Player player, Race race, String npcL10n, int points, boolean isVictim, boolean shouldRewardPvpKill) {
		super.updatePoints(player, race, npcL10n, points, isVictim, shouldRewardPvpKill);
		if (instanceScore.isStartProgress() && Math.abs(instanceScore.getAsmodiansPoints() - instanceScore.getElyosPoints()) >= 20000)
			onStop(false);
	}

	@Override
	public void onDie(Npc npc) {
		switch (npc.getNpcId()) {
			case 233327, 233329 -> updatePoints(null, Race.ELYOS, null, -4500);
			case 233328, 233330 -> updatePoints(null, Race.ASMODIANS, null, -4500);
		}
		Player player = npc.getAggroList().getMostPlayerDamage();
		if (player != null) {
			// scores from npc_scores.xml
			int points = switch (npc.getNpcId()) {
				case 233321, 233322, 233323 -> 3500;
				case 233324, 233325, 233326 -> 2100;
				case 232852, 232855, 232856 -> 1250;
				case 232859, 232860 -> 500;
				case 701807, 701808, 701909, 701910, 701911, 701912 -> 225;
				case 232847, 232848, 232849, 232850, 232851, 233261 -> 140;
				case 801771, 801773 -> 75;
				case 232841, 232842, 232843, 232844, 232845, 232846, 233260 -> 50;
				default -> 0;
			};
			if (points > 0)
				updatePoints(player, player.getRace(), npc.getObjectTemplate().getL10n(), points);
		}
		if (isDrakanGeneral(npc) && instanceScore.isStartProgress()) // points must be added before the score is frozen
			onStop(true);
	}

	@Override
	public void handleUseItemFinish(Player player, Npc npc) {
		if (player == null)
			return;
		int points = switch (npc.getNpcId()) {
			case 801903 -> 1500;
			case 232855, 232856 -> 1250; // rescued legion centurion
			case 801772, 701906, 701907, 701908 -> 525;
			case 801766, 801767, 801818, 801819, 801820, 801821 -> 225;
			case 730861, 730878, 730879, 730880 -> { // captured spawn point is replaced by the capturing faction's one
				spawn(player.getRace() == Race.ELYOS ? 701900 : 701901, npc.getX(), npc.getY(), npc.getZ(), npc.getHeading());
				yield 200;
			}
			default -> 0;
		};
		if (points == 0)
			return;
		updatePoints(player, player.getRace(), npc.getObjectTemplate().getL10n(), points);
		npc.getController().delete();
	}

	private void openFirstDoors() {
		instance.setDoorState(4, true);
		instance.setDoorState(8, true);
		instance.setDoorState(10, true);
		instance.setDoorState(11, true);
	}

	@Override
	protected int getReinforceMemberPhaseDelay() {
		return 120000;
	}

	@Override
	public void onInstanceCreate() {
		instanceScore = new PvpInstanceScore<>(8750, 1750, 1750); // instant_dungeon_battleground.xml
		super.onInstanceCreate();
		spawnChiefCamps();
	}

	private void spawnChiefCamps() {
		// retail: each camp rolls 1/3 Elyos centurion, 1/3 Asmodian centurion, 1/3 Drakan leader with two guards
		for (ChiefCamp camp : chiefCamps) {
			switch (Rnd.nextInt(3)) {
				case 0 -> spawnAtGround(232855, camp.guard2X(), camp.guard2Y(), camp);
				case 1 -> spawnAtGround(232856, camp.guard2X(), camp.guard2Y(), camp);
				default -> {
					spawnAtGround(232852, camp.leaderX(), camp.leaderY(), camp);
					spawnAtGround(232846, camp.guard1X(), camp.guard1Y(), camp);
					spawnAtGround(232846, camp.guard2X(), camp.guard2Y(), camp);
				}
			}
		}
	}

	// retail z is above the server geo
	private void spawnAtGround(int npcId, float x, float y, ChiefCamp camp) {
		float z = GeoService.getInstance().getZ(mapId, x, y, camp.z(), camp.z() - 4, instance.getInstanceId());
		spawn(npcId, x, y, Float.isNaN(z) ? camp.z() : z, camp.heading());
	}

	@Override
	public void portToStartPosition(Player player) {
		boolean useAlternativePos = player.isInAlliance() && player.getPlayerAllianceGroup().getObjectId() == 1001;
		if (player.getRace() == Race.ELYOS && raceStartPosition == 0 || player.getRace() == Race.ASMODIANS && raceStartPosition != 0) {
			if (useAlternativePos)
				TeleportService.teleportTo(player, instance.getMapId(), instance.getInstanceId(), 1099.0986f, 1541.5055f, 585.0f);
			else
				TeleportService.teleportTo(player, instance.getMapId(), instance.getInstanceId(), 1535.6466f, 1573.8773f, 612.4217f);
		} else {
			if (useAlternativePos)
				TeleportService.teleportTo(player, instance.getMapId(), instance.getInstanceId(), 1446.6449f, 1232.9314f, 585.0623f);
			else
				TeleportService.teleportTo(player, instance.getMapId(), instance.getInstanceId(), 1204.9689f, 1350.8196f, 612.91205f);
		}
	}

	@Override
	public void onEnterZone(Player player, ZoneInstance zone) {
		if (zone.matches("LAMINA_301120000"))
			instance.setDoorState(144, true); // crash airship
		else if (zone.matches("SPERO_301120000"))
			instance.setDoorState(5, true); // crash airship
	}

	private record ChiefCamp(float leaderX, float leaderY, float guard1X, float guard1Y, float guard2X, float guard2Y, float z, byte heading) {}
}
