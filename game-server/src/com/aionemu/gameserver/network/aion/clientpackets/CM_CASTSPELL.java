package com.aionemu.gameserver.network.aion.clientpackets;

import java.util.Set;

import com.aionemu.gameserver.configs.main.SecurityConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.ActionState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.AionConnection.State;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.skillengine.model.CastTargetType;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.utils.audit.AuditLogger;
import com.aionemu.gameserver.utils.audit.MotionAudit;

/**
 * @author alexa026, rhys2002
 */
public class CM_CASTSPELL extends AionClientPacket {

	/**
	 * Hard ceiling for the paths that skip the corridor in Skill.updateHitTime. Stricter than retail, which caps at 20000. The longest hit time the
	 * motion data can produce is 6200, at the slowest attack speed the stat caps allow, so raise it only if that changes.
	 */
	private static final int MAX_HIT_TIME_MILLIS = 8000;
	/** Bit of the level byte that the client sets when its bot detection fired */
	private static final int BOT_FLAG = 0x80;

	private final long receiveTime = System.currentTimeMillis();
	/** Id of the skill to cast, or 0 to cancel everything the player is doing */
	private int skillId;
	/** The level the client asks to cast, the one in its skill panel; it may be lower than the learned level, but not higher */
	private int level;
	private boolean botFlag;
	private CastTargetType targetType;
	/** The target of a cast at a party member out of sight; casts at the selected target go at the server's target instead */
	private int targetObjectId;
	/** The point of a cast at the ground, or the impact point of a cannon shot */
	private float x, y, z;
	/** Milliseconds from the end of the cast until the hit, as the client computed them from the animation and the flight of the projectile */
	private int hitTime;
	/** Checksum of the client's data of the skill */
	private int skillChecksum;

	public CM_CASTSPELL(int opcode, Set<State> validStates) {
		super(opcode, validStates);
	}

	@Override
	protected void readImpl() {
		skillId = readUH();
		int levelAndFlag = readUC();
		level = levelAndFlag & ~BOT_FLAG;
		botFlag = (levelAndFlag & BOT_FLAG) != 0;
		targetType = CastTargetType.get(readUC());
		if (targetType != null) {
			switch (targetType) {
				case TARGET, PARTY_MEMBER_OUT_OF_SIGHT, INVALID -> targetObjectId = readD();
				case POINT -> readPoint();
				case CANNON -> { // eleven words: only the 8th to 10th, the impact point, mean anything, and clients skip the others too
					readB(28);
					readPoint();
					readD();
				}
			}
		}
		hitTime = Math.min(readUH(), MAX_HIT_TIME_MILLIS);
		skillChecksum = readD();
	}

	private void readPoint() {
		x = readF();
		y = readF();
		z = readF();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player.isDead()) {
			sendPacket(SM_SYSTEM_MESSAGE.STR_SKILL_CANT_CAST(ActionState.DEAD.getL10n()));
			return;
		}
		if (skillId == 0) {
			player.getController().cancelActions();
			return;
		}
		if (isTooEarly(player))
			return;
		if (botFlag) // the cast goes on, the flag only marks the player
			AuditLogger.log(player, "cast skill " + skillId + " with the bot flag of the client set", false);

		SkillTemplate template = DataManager.SKILL_DATA.getSkillTemplate(skillId);
		if (template == null || hasWrongChecksum(player, template) || !template.isCastableByClient())
			return;
		// the client sends no cannon shots, and the invalid type is never castable
		if (targetType == null || targetType == CastTargetType.CANNON || targetType == CastTargetType.INVALID)
			return;
		if (DataManager.PET_SKILL_DATA.isPetOrderSkill(skillId) && (player.getSummon() == null || !player.getSummon().isPet())) {
			sendPacket(SM_SYSTEM_MESSAGE.STR_SKILL_NOT_NEED_PET());
			return;
		}

		player.getController().cancelActions();
		player.getController().useSkill(template, targetType, targetObjectId, x, y, z, hitTime, level);
	}

	/**
	 * @return True if the animation of the previous skill still holds the next one
	 */
	private boolean isTooEarly(Player player) {
		long tooEarlyMillis = player.getNextSkillUse() - receiveTime;
		if (tooEarlyMillis <= 0)
			return false;
		Skill castingSkill = player.getCastingSkill();
		SkillTemplate blockingSkill = castingSkill == null ? player.getLastSkill() : castingSkill.getSkillTemplate();
		int blockingSkillId = blockingSkill == null ? 0 : blockingSkill.getSkillId();
		MotionAudit.recordSkillTooEarly(player, skillId, tooEarlyMillis, blockingSkillId);
		MotionAudit.log(player, "tried to use skill " + skillId + " " + tooEarlyMillis + " ms too early. Blocking skill: " + blockingSkillId);
		if (player.getNextSkillUse() <= System.currentTimeMillis()) // the hold ran out while the packet waited for execution
			return false;
		sendPacket(SM_SYSTEM_MESSAGE.STR_SKILL_NOT_READY());
		return true;
	}

	/**
	 * @return True if the client's data of the skill differs from the server's, which only modified client data or another client version causes
	 */
	private boolean hasWrongChecksum(Player player, SkillTemplate template) {
		if (!SecurityConfig.CHECK_SKILL_CHECKSUM || template.getClientChecksum() == 0 || skillChecksum == template.getClientChecksum())
			return false;
		if (getConnection().isFirstSkillChecksumMismatch(skillId))
			AuditLogger.log(player, "cast skill %d with checksum %d instead of %d, the client's skill data is modified or of another version"
				.formatted(skillId, skillChecksum, template.getClientChecksum()), false);
		return true;
	}
}
