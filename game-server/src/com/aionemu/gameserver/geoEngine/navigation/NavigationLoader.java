package com.aionemu.gameserver.geoEngine.navigation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.geoEngine.models.GeoMap;
import com.aionemu.gameserver.geoEngine.navigation.model.NavigationCodec;
import com.aionemu.gameserver.geoEngine.navigation.model.TerrainHeightResolver;

/**
 * Loads the navigation graphs written by the geobuilder: {@code <mapId>.nav} files, each an uncompressed NAV v2 container.
 * A missing, broken or unsupported file only means that the map has no navigation.
 */
public final class NavigationLoader {

	private static final Logger log = LoggerFactory.getLogger(NavigationLoader.class);
	private static final String FILE_EXTENSION = ".nav";
	private static final long MAX_FILE_BYTES = 256L * 1024 * 1024;
	private static final TerrainHeightResolver NO_TERRAIN = (x, y) -> Float.NaN;

	private NavigationLoader() {
	}

	/**
	 * Loads the navigation graph of every map that has a {@code <mapId>.nav} file in the directory. Terrain cells are resolved with the map's
	 * terrain, or NaN if the map has none.
	 *
	 * @return the navigation by map id; maps without a usable file are left out
	 */
	public static Map<Integer, LoadedNavigation> loadMaps(Collection<GeoMap> maps, Path directory) {
		long start = System.currentTimeMillis();
		Map<Integer, LoadedNavigation> graphs = new ConcurrentHashMap<>();
		if (!Files.isDirectory(directory)) {
			log.warn("Navigation directory {} does not exist, no navigation loaded", directory);
			return graphs;
		}
		AtomicInteger missing = new AtomicInteger();
		AtomicInteger failed = new AtomicInteger();
		maps.parallelStream().forEach(map -> loadMap(map, directory, graphs, missing, failed));
		log.info("Loaded navigation for {} maps, {} without file, {} failed, in {} ms", graphs.size(), missing.get(), failed.get(),
			System.currentTimeMillis() - start);
		return graphs;
	}

	private static void loadMap(GeoMap map, Path directory, Map<Integer, LoadedNavigation> graphs, AtomicInteger missing, AtomicInteger failed) {
		Path file = directory.resolve(map.getMapId() + FILE_EXTENSION);
		if (!Files.isRegularFile(file)) {
			log.debug("No navigation file {} for map {}", file, map.getMapId());
			missing.incrementAndGet();
			return;
		}
		TerrainHeightResolver terrain = map.hasTerrain() ? map.getTerrain()::getBilinearZAt : NO_TERRAIN;
		try {
			graphs.put(map.getMapId(), load(file, terrain));
		} catch (IOException | RuntimeException e) {
			failed.incrementAndGet();
			log.warn("Navigation file {} could not be loaded, map {} has no navigation: {}", file, map.getMapId(), e.toString());
		}
	}

	/**
	 * Reads one {@code .nav} file and builds its graph. The tile count comes from the container itself.
	 *
	 * @throws IOException if the file is missing, too large or not a valid NAV v2 container
	 */
	public static LoadedNavigation load(Path file, TerrainHeightResolver terrain) throws IOException {
		long size = Files.size(file);
		if (size > MAX_FILE_BYTES)
			throw new IOException(".nav container exceeds " + MAX_FILE_BYTES + " bytes");
		return NavigationCodec.decode(Files.readAllBytes(file), terrain);
	}
}
