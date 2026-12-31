package com.aionemu.gameserver.network.aion.serverpackets;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.house.PlayerScript;
import com.aionemu.gameserver.model.siege.ArtifactLocation;
import com.aionemu.gameserver.model.siege.ArtifactStatus;
import com.aionemu.gameserver.model.team.legion.LegionMember;
import com.aionemu.gameserver.model.team.legion.LegionRank;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;

class SharedPacketSnapshotTest {

	@Test
	void preservesSiegeTransitionsBeforeTheFirstWrite() {
		ArtifactLocation location = new ArtifactLocation(null) {
			@Override
			public int getLocationId() {
				return 123;
			}
		};
		location.setStatus(ArtifactStatus.ACTIVATION);
		location.setUnderShield(true);
		SM_ABYSS_ARTIFACT_INFO3 artifact = new SM_ABYSS_ARTIFACT_INFO3(List.of(location));
		SM_SHIELD_EFFECT shield = new SM_SHIELD_EFFECT(List.of(location));
		location.setStatus(ArtifactStatus.IDLE);
		location.setUnderShield(false);

		assertArrayEquals(new byte[] { 1, 0, (byte) 0xCF, 4, 0, 0, (byte) ArtifactStatus.ACTIVATION.getValue(), 0, 0, 0, 0 }, body(artifact));
		assertArrayEquals(new byte[] { 1, 0, 123, 0, 0, 0, 1 }, body(shield));
		assertArrayEquals(new byte[] { 1, 0, 123, 0, 0, 0, 0 }, body(new SM_SHIELD_EFFECT(List.of(location))));
	}

	@Test
	void capturesMemberRankBeforePromotion() {
		LegionMember member = new LegionMember(42, null) {
			@Override
			public PlayerClass getPlayerClass() {
				return PlayerClass.WARRIOR;
			}
		};
		SM_LEGION_UPDATE_MEMBER packet = new SM_LEGION_UPDATE_MEMBER(member);
		member.setRank(LegionRank.DEPUTY);
		assertEquals(LegionRank.VOLUNTEER.getRankId(), body(packet)[4]);
		assertEquals(LegionRank.DEPUTY.getRankId(), body(new SM_LEGION_UPDATE_MEMBER(member))[4]);
	}

	@Test
	void retainsPayloadAndIsolatesReceiverBuffers() {
		byte[] payload = { 11, 12 };
		SM_GROUP_DATA_EXCHANGE packet = new SM_GROUP_DATA_EXCHANGE((byte) 9, payload);
		payload[0] = 0;
		packet.prepare();
		byte[] first = body(packet);
		assertEquals(11, first[6]);
		first[6] = 0;
		assertEquals(11, body(packet)[6]);
	}

	@Test
	void keepsScriptCountAndContentsTogether() {
		var scripts = new ArrayList<PlayerScript>();
		SM_HOUSE_SCRIPTS packet = new SM_HOUSE_SCRIPTS(42, scripts);
		scripts.add(new PlayerScript(1, null, 0));
		assertArrayEquals(new byte[] { 42, 0, 0, 0, 0, 0 }, body(packet));
	}

	private static byte[] body(SharedServerPacket packet) {
		ByteBuf buffer = Unpooled.buffer();
		try {
			packet.write(null, buffer);
			assertEquals(buffer.readableBytes(), buffer.getUnsignedShortLE(0));
			return ByteBufUtil.getBytes(buffer.skipBytes(7));
		} finally {
			buffer.release();
		}
	}
}
