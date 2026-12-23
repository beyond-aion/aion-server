package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.account.Account;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SECURITY_TOKEN;
import com.aionemu.gameserver.services.player.SecurityTokenService;

/**
 * @author ginho1
 */
public class CM_SECURITY_TOKEN extends AionClientPacket {

	@Override
	protected void readImpl() {
	}

	@Override
	protected void runImpl() {
		Account account = getConnection().getAccount();
		if (account == null)
			return;
		if (account.getSecurityToken().equals(""))
			SecurityTokenService.generateToken(account);
		sendPacket(new SM_SECURITY_TOKEN(account.getSecurityToken().getBytes()));
	}
}
