package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.skillengine.model.CastTargetType;

/**
 * This packet show casting spell animation.
 * 
 * @author alexa026, rhys2002
 */
public class SM_CASTSPELL extends AionServerPacket {

	private final Creature effector;
	private final int spellId;
	private final int level;
	private final CastTargetType targetType;
	private final int targetObjectId;
	private final int castDuration;
	private final float castSpeed;
	private final boolean allowAnimationBoostByCastSpeed;

	private float x;
	private float y;
	private float z;

	public SM_CASTSPELL(Creature effector, int spellId, int level, CastTargetType targetType, int targetObjectId, int castDuration, float castSpeed, boolean allowAnimationBoostByCastSpeed) {
		this.effector = effector;
		this.spellId = spellId;
		this.level = level;
		this.targetType = targetType;
		this.targetObjectId = targetObjectId;
		this.castDuration = castDuration;
		this.castSpeed = castSpeed;
		this.allowAnimationBoostByCastSpeed = allowAnimationBoostByCastSpeed;
	}

	public SM_CASTSPELL(Creature effector, int spellId, int level, CastTargetType targetType, float x, float y, float z, int castDuration, float castSpeed, boolean allowAnimationBoostByCastSpeed) {
		this(effector, spellId, level, targetType, 0, castDuration, castSpeed, allowAnimationBoostByCastSpeed);
		this.x = x;
		this.y = y;
		this.z = z;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(effector.getObjectId());
		writeH(spellId);
		writeC(level);
		writeC(targetType.getId());
		switch (targetType) {
			case TARGET, PARTY_MEMBER_OUT_OF_SIGHT -> writeD(targetObjectId);
			case POINT -> {
				writeF(x);
				writeF(y);
				writeF(z);
			}
			default -> throw new IllegalArgumentException("Cast target type " + targetType + " is never sent");
		}
		writeH(castDuration);
		writeC(0); // unused
		writeF(castSpeed);
		writeC(allowAnimationBoostByCastSpeed ? 1 : 0); // affects animation time of the next skill based on castSpeed (valid range: 0.5f - 1f)
	}
}
