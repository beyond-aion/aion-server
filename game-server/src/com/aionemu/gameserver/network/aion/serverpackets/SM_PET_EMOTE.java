package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Pet;
import com.aionemu.gameserver.model.gameobjects.PetEmote;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author ATracer, Neon
 */
public class SM_PET_EMOTE extends SharedServerPacket {

	private final int petId;
	private float x, y, z;
	private byte heading;
	private float targetX, targetY, targetZ;
	private final PetEmote emote;
	private final int actionParam;

	public SM_PET_EMOTE(Pet pet, PetEmote emote) {
		this(pet, emote, 0);
	}

	public SM_PET_EMOTE(Pet pet, PetEmote emote, int actionParam) {
		petId = pet.getObjectId();
		this.emote = emote;
		this.actionParam = actionParam;
		if (emote == PetEmote.MOVETO || emote == PetEmote.MOVE_STOP || emote == PetEmote.MOVE_POSITION_UPDATE) {
			x = pet.getX();
			y = pet.getY();
			z = pet.getZ();
			heading = pet.getHeading();
			if (emote == PetEmote.MOVETO) {
				targetX = pet.getMoveController().getTargetX2();
				targetY = pet.getMoveController().getTargetY2();
				targetZ = pet.getMoveController().getTargetZ2();
			}
		}
	}

	@Override
	protected void writeImpl() {
		writeD(petId);
		writeC(emote.getEmoteId());
		switch (emote) {
			case MOVE_STOP, MOVE_POSITION_UPDATE, MOVETO -> {
				writeF(x);
				writeF(y);
				writeF(z);
				writeC(heading);
				if (emote == PetEmote.MOVETO) {
					writeF(targetX);
					writeF(targetY);
					writeF(targetZ);
				}
			}
			default -> writeH(actionParam);
		}
	}
}
