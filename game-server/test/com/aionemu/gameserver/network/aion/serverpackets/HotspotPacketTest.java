package com.aionemu.gameserver.network.aion.serverpackets;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.actions.HotspotAction;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

class HotspotPacketTest {

	@Test
	void decodesHotspotActionsByWireId() {
		assertSame(HotspotAction.COOLDOWN, HotspotAction.getById(0));
		assertSame(HotspotAction.START, HotspotAction.getById(1));
		assertSame(HotspotAction.CANCEL, HotspotAction.getById(2));
		assertSame(HotspotAction.COMPLETE, HotspotAction.getById(3));
		assertNull(HotspotAction.getById(255));
	}

	@Test
	void loginContainsOnlyRemainingSeconds() {
		assertBody(SM_BIND_POINT_TELEPORT.cooldown(0), 0, 0);
		assertBody(SM_BIND_POINT_TELEPORT.cooldown(523), 0, 523);
	}

	@Test
	void castPacketsIncludeOnlyFieldsForTheirAction() {
		assertBody(SM_BIND_POINT_TELEPORT.start(131685, 24), 1, 131685, 24);
		assertBody(SM_BIND_POINT_TELEPORT.cancel(131685), 2, 131685);
		assertBody(SM_BIND_POINT_TELEPORT.complete(131685, 24, 600), 3, 131685, 24, 600);
	}

	private static void assertBody(SM_BIND_POINT_TELEPORT packet, int action, int... fields) {
		ByteBuf buffer = Unpooled.buffer();
		try {
			packet.write(null, buffer);
			assertEquals(8 + fields.length * 4, buffer.readUnsignedShortLE());
			buffer.skipBytes(5);
			assertEquals(action, buffer.readUnsignedByte());
			for (int field : fields)
				assertEquals(field, buffer.readIntLE());
			assertFalse(buffer.isReadable());
		} finally {
			buffer.release();
		}
	}
}
