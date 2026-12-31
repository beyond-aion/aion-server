package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.Collection;
import java.util.List;

import com.aionemu.gameserver.model.siege.ArtifactLocation;
import com.aionemu.gameserver.network.aion.SharedServerPacket;
import com.aionemu.gameserver.services.SiegeService;

public class SM_ABYSS_ARTIFACT_INFO3 extends SharedServerPacket {

	private record Artifact(int locationId, int status) {

		Artifact(ArtifactLocation location) {
			this(location.getLocationId(), location.getStatus().getValue());
		}
	}

	private final List<Artifact> locations;

	public SM_ABYSS_ARTIFACT_INFO3(Collection<ArtifactLocation> locations) {
		this.locations = locations.stream().map(Artifact::new).toList();
	}

	public SM_ABYSS_ARTIFACT_INFO3(int locationId) {
		locations = List.of(new Artifact(SiegeService.getInstance().getArtifact(locationId)));
	}

	@Override
	protected void writeImpl() {
		writeH(locations.size());
		for (Artifact location : locations) {
			writeD(location.locationId() * 10 + 1);
			writeC(location.status());
			writeD(0);
		}
	}
}
