package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.configs.administration.AdminConfig;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Updates the account status, such as the builder level and BM (Billing/Membership) properties.
 * 
 * @author pixfid, Rolandas, Yeats, Neon
 */
public class SM_ACCOUNT_PROPERTIES extends AionServerPacket {

	public SM_ACCOUNT_PROPERTIES() {
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(con.getAccount().getAccessLevel() >= AdminConfig.GM_PANEL ? 1 : 0); // builder level (1..5 enables GM panel/windows and disables client-side faction restriction for char creation)
		writeD(0); // in-game block mask (0x1 = no move, 0x2 = no chat, 0x4 = no shop): 0x2 only blocks chat-server channels and 0x1/0x4 are ignored
		writeQ(0); // BMRestrict bitmask (63 flags: bit 4, 24, 25 = chat channels, bit 47..54 = character slots, bit 55 = find group, bit 62 = housing object placement, the rest are ignored)
		writeQ(0); // BMBonus bitmask (0x1 = ap_get, 0x2 = ec_1_reward, 0x4 = ec_2_reward, 0x8 = ec_3_reward, 0x10 = vital_point / strong energy of repose)
		writeD(0); // BMPack bitmask (bit 0..10 = Pack_1..Pack_11, e.g. 0x8 = Pack_4 / Gold Pack; bit 11 = Char_Slot_8), purchase information in the profile window
		writeD(4); // BMAccountType (0 = FullSubscription, 1 = Trial, 2 = Free / Starter, 3 = Bronze, 4 = Silver / Veteran), account level in the profile window
	}
}
