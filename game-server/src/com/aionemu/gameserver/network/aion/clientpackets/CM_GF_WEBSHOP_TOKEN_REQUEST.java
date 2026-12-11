package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_GF_WEBSHOP_TOKEN_RESPONSE;

/**
 * Client sends this packet if started with -st parameter.
 * 
 * @author Artur
 */
public class CM_GF_WEBSHOP_TOKEN_REQUEST extends AionClientPacket {

	@Override
	protected void readImpl() {
	}

	@Override
	protected void runImpl() {
		sendPacket(new SM_GF_WEBSHOP_TOKEN_RESPONSE("")); // TODO
	}
}
