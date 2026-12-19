package com.aionemu.gameserver.geoEngine;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferUShort;
import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.GameServerError;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.bounding.BoundingVolume;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.models.GeoMap;
import com.aionemu.gameserver.geoEngine.models.Terrain;
import com.aionemu.gameserver.geoEngine.scene.*;
import com.aionemu.gameserver.model.templates.world.WorldMapTemplate;
import com.aionemu.gameserver.services.ShieldService;
import com.aionemu.gameserver.utils.ThreadPoolManager;

/**
 * @author Mr. Poke, Neon, Yeats
 */
public class GeoWorldLoader {

	private static final Logger log = LoggerFactory.getLogger(GeoWorldLoader.class);
	private static final Path GEO_DIR = Path.of("data/geo/");

	public static void load(Collection<GeoMap> maps) {
		if (GeoDataConfig.MODE == Mode.ON)
			loadTerrains(maps);
		load(maps, loadMeshes());
		maps.parallelStream().forEach(GeoMap::indexMeshMaterials);
		// preload mesh collision data for responsive initial collision checks and predictable memory usage
		ThreadPoolManager.getInstance()
			.executeLongRunning(() -> maps.parallelStream().flatMap(m -> m.getGeometries().map(Geometry::getMesh)).distinct().forEach(Mesh::createCollisionData));
	}

	/**
	 * Loads heightmap and material data from PNG images and assigns it to all maps matching the file name.<br>
	 * Since terrain data is static, it is safe to share it between maps.
	 */
	private static void loadTerrains(Collection<GeoMap> maps) {
		Map<GeoMap, Terrain> terrainByMap = new ConcurrentHashMap<>();
		try (var paths = Files.find(GEO_DIR, 1, (p, attr) -> attr.isRegularFile() && p.toString().toLowerCase().endsWith(".png"))) {
			paths.parallel().forEach(path -> {
				BufferedImage image = null;
				Set<String> mapIds = Stream.of(path.getFileName().toString().split(",")).collect(Collectors.toSet());
				for (GeoMap map : maps) {
					if (mapIds.isEmpty())
						break;
					if (mapIds.removeIf(mapId -> mapId.startsWith(String.valueOf(map.getMapId())))) {
						if (image == null) {
							try {
								image = ImageIO.read(path.toFile());
							} catch (IOException e) {
								throw new RuntimeException(e);
							}
						}
						Terrain terrain = terrainByMap.computeIfAbsent(map, k -> new Terrain());
						switch (image.getRaster().getDataBuffer()) {
							case DataBufferUShort heightmap -> terrain.setHeightmap(heightmap.getData(), image.getWidth(), image.getHeight());
							case DataBufferByte materials -> terrain.setMaterials(materials.getData(), image.getWidth(), image.getHeight());
							default -> log.warn("{} is not a supported terrain data format", path);
						}
					}
				}
				mapIds.forEach(mapId -> log.warn("{} of {} could not be associated with a map", mapId, path));
			});
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		terrainByMap.forEach((map, terrain) -> {
			if (terrain.hasHeightmap())
				map.setTerrain(terrain);
			else
				log.warn("Missing terrain heightmap for {}", map.getMapId());
		});
		long terrainMapCount = maps.stream().filter(GeoMap::hasTerrain).count();
		if (terrainMapCount == 0)
			log.warn("No terrains were loaded");
		else
			log.info("Loaded terrains for {} maps", terrainMapCount);
		if (maps.stream().noneMatch(GeoMap::hasTerrainMaterials))
			log.warn("No terrain materials were loaded");
	}

	private static void load(Collection<GeoMap> maps, Map<String, Node> models) {
		Set<String> missingMeshes = ConcurrentHashMap.newKeySet();
		maps.parallelStream().forEach(map -> loadWorld(map, models, missingMeshes));
		if (!missingMeshes.isEmpty())
			log.warn("{} meshes are missing:\n{}", missingMeshes.size(), missingMeshes.stream().sorted().collect(Collectors.joining("\n")));
		long loadedMaps = maps.stream().filter(m -> m.getQuantity() > 0).count();
		if (loadedMaps == 0) {
			log.warn("No geo maps loaded");
		} else {
			log.info("Loaded {} entities on {} maps", maps.stream().mapToLong(GeoMap::getEntityCount).sum(), loadedMaps);
		}
	}

	private static Map<String, Node> loadMeshes() {
		Map<String, Node> geoms = new HashMap<>();
		try (FileChannel roChannel = FileChannel.open(GEO_DIR.resolve("models.mesh"))) {
			MappedByteBuffer geo = roChannel.map(FileChannel.MapMode.READ_ONLY, 0, roChannel.size());
			while (geo.hasRemaining()) {
				int nameLength = geo.getShort() & 0xFFFF;
				byte[] nameByte = new byte[nameLength];
				geo.get(nameByte);
				String name = new String(nameByte);
				Node node = new Node(null);
				byte intentions = 0;
				int modelCount = geo.get() & 0xFF;
				for (int c = 0; c < modelCount; c++) {
					Mesh m = new Mesh();

					int vertices = geo.getShort() & 0xFFFF;
					int verticesBytes = vertices * 3 * 4; // 3 floats per vertex (x, y, z), 4 bytes each
					m.setVertices(geo.slice(geo.position(), verticesBytes).asFloatBuffer());
					geo.position(geo.position() + verticesBytes);

					int faces = geo.getShort() & 0xFFFF;
					byte indexSize = geo.get();
					int facesBytes = faces * 3 * indexSize; // 3 vertex indices per face, `indexSize` bytes each
					switch (indexSize) {
						case 1 -> m.setIndices(geo.slice(geo.position(), facesBytes));
						case 2 -> m.setIndices(geo.slice(geo.position(), facesBytes).asShortBuffer());
						default -> throw new IOException("Index size " + indexSize + " is not supported");
					}
					geo.position(geo.position() + facesBytes);

					m.setMaterialId(geo.get());
					m.setCollisionIntentions(geo.get());
					if (GeoDataConfig.MODE == Mode.MATERIALS_ONLY && m.getMaterialId() == 0)
						continue;
					intentions |= m.getCollisionIntentions();
					if (node.getName() == null && (m.getMaterialId() == 11 || DataManager.MATERIAL_DATA.getTemplate(m.getMaterialId()) != null))
						node.setName(name);
					node.attachChild(new Geometry(name, m));
				}
				if (node.getQuantity() == 0)
					continue;
				node.setCollisionIntentions(intentions);
				if (!name.contains("|")) {
					geoms.put(name, node);
				} else {
					for (String n : name.split("\\|")) {
						Node clone = node.clone();
						if (clone.getName() != null)
							clone.setName(n);
						for (Spatial child : clone.getChildren())
							child.setName(n);
						geoms.put(n, clone);
					}
				}
			}
		} catch (IOException | CloneNotSupportedException e) {
			throw new GameServerError("Could not load meshes", e);
		}
		log.info("Loaded {} meshes", geoms.size());
		return geoms;
	}

	private static void loadWorld(GeoMap map, Map<String, Node> models, Set<String> missingMeshes) {
		Path geoFile = GEO_DIR.resolve(map.getMapId() + ".geo");
		if (!Files.isRegularFile(geoFile)) {
			WorldMapTemplate template = DataManager.WORLD_MAPS_DATA.getTemplate(map.getMapId());
			boolean shouldHaveEntities = template.getWorldSize() != 0 && !template.isPrison() && !template.getName().equalsIgnoreCase("IDTest_Dungeon") && !template.getName().equalsIgnoreCase("System_Basic");
			if (shouldHaveEntities)
				log.warn("{} is missing", geoFile);
			return;
		}
		try (FileChannel roChannel = FileChannel.open((geoFile))) {
			MappedByteBuffer geo = roChannel.map(FileChannel.MapMode.READ_ONLY, 0, roChannel.size());
			while (geo.hasRemaining()) {
				byte[] nameByte = new byte[geo.getShort() & 0xFFFF];
				geo.get(nameByte);
				String name = new String(nameByte);
				int entryCount = geo.getShort() & 0xFFFF;
				Node model = models.get(name);
				for (int n = 0; n < entryCount; n++) {
					Vector3f loc = new Vector3f(geo.getFloat(), geo.getFloat(), geo.getFloat());
					Matrix3f matrix3f = new Matrix3f();
					for (int i = 0; i < 3; i++)
						for (int j = 0; j < 3; j++)
							matrix3f.set(i, j, geo.getFloat());
					byte typeAndFlags = geo.get();
					byte type = (byte) (typeAndFlags & 0x7F);
					boolean unitScale = (typeAndFlags & 0x80) != 0; // scale (1, 1, 1) is not stored
					Vector3f scale = unitScale ? Vector3f.UNIT_XYZ : new Vector3f(geo.getFloat(), geo.getFloat(), geo.getFloat());
					short id = geo.getShort();
					byte level = geo.get();
					Node node = model;
					if (node != null) {
						if (type > 0) {
							DespawnableNode despawnableNode = isShield(node) ? new ShieldNode() : createDespawnableNode(type, id, level);
							despawnableNode.copyFrom(node);
							node = despawnableNode;
						}
						Spatial attached = attachToMapAndRegisterMaterialMeshes(map, node, matrix3f, loc, scale);
						if (attached instanceof TownObjectNode townEntity) {
							// replicate client logic: find .cgfs for higher town levels or reuse current one
							for (int townLevel = level + 1; townLevel <= 5; townLevel++) {
								String townEntityName = name.replace("_01.cgf", "_0" + townLevel + ".cgf");
								Node townModel = models.get(townEntityName);
								if (townModel == null) {
									townEntity.addLevel(townLevel);
								} else {
									TownObjectNode townNode = new TownObjectNode(townEntity.getTownId(), (byte) townLevel);
									townNode.copyFrom(townModel);
									townEntity = (TownObjectNode) attachToMapAndRegisterMaterialMeshes(map, townNode, matrix3f, loc, scale);
								}
							}
						}
					} else if (GeoDataConfig.MODE != Mode.MATERIALS_ONLY) {
						missingMeshes.add(name);
					}
				}
			}
		} catch (Exception e) {
			throw new GameServerError("Could not load " + geoFile, e);
		}
		map.updateModelBound();
	}

	private static DespawnableNode createDespawnableNode(byte type, int id, byte level) {
		if (type != 5 && level != 0)
			throw new IllegalArgumentException("Unexpected value in town level field for non-town entity");
		return switch (type) {
			case 1 -> new EventNode(id);
			case 2 -> new PlaceableNode(id);
			case 3 -> new HouseNode(id);
			case 4 -> new HouseDoorNode(id);
			case 5 -> new TownObjectNode(id, level);
			case 6 -> new DoorNode(id, false);
			case 7 -> new DoorNode(id, true);
			default -> throw new IllegalArgumentException("Invalid despawnable type " + type);
		};
	}

	private static boolean isShield(Node node) {
		for (Spatial child : node.getChildren()) {
			if (child instanceof Geometry geom && geom.getMaterialId() == 11)
				return true;
		}
		return false;
	}

	private static Spatial attachToMapAndRegisterMaterialMeshes(GeoMap map, Node node, Matrix3f matrix3f, Vector3f loc, Vector3f scale)
		throws CloneNotSupportedException {
		Spatial target = !(node instanceof DespawnableNode) && node.getQuantity() == 1 ? node.getChild(0) : node;
		Spatial attached = attachChild(map, target, matrix3f, loc, scale);
		registerMaterialMeshes(attached, map.getMapId(), 0);
		return attached;
	}

	private static Spatial attachChild(GeoMap map, Spatial node, Matrix3f matrix, Vector3f location, Vector3f scale) throws CloneNotSupportedException {
		Spatial nodeClone = node.clone();
		nodeClone.setTransform(matrix, location, scale);
		nodeClone.updateModelBound();
		map.attachChild(nodeClone);
		return nodeClone;
	}

	private static void registerMaterialMeshes(Spatial spatial, int worldId, int childNumber) {
		switch (spatial) {
			case Node node -> {
				for (int i = 0; i < node.getQuantity(); i++)
					registerMaterialMeshes(node.getChild(i), worldId, node.getQuantity() == 1 ? 0 : i + 1);
			}
			case Geometry geometry -> registerMaterialMesh(geometry, worldId, childNumber);
		}
	}

	private static void registerMaterialMesh(Geometry geometry, int worldId, int childNumber) {
		if ((geometry.getCollisionIntentions() & CollisionIntention.MATERIAL.getId()) != 0) {
			BoundingVolume wb = geometry.getWorldBound();
			int regionId = getVectorHash(wb.getCenterX(), wb.getCenterY(), wb.getCenterZ());
			int index = geometry.getName().lastIndexOf('/');
			int dotIndex = geometry.getName().lastIndexOf('.');
			String name = geometry.getName().substring(index + 1, dotIndex).toUpperCase();
			if (childNumber > 0)
				name += "_CHILD" + childNumber;
			geometry.setName(name + "_" + regionId);
			if (geometry.getParent() instanceof ShieldNode shieldNode)
				ShieldService.getInstance().registerShield(worldId, shieldNode);
		}
	}

	/**
	 * Hash formula from paper <a href="http://www.beosil.com/download/CollisionDetectionHashing_VMV03.pdf">
	 * Optimized Spatial Hashing for Collision Detection of Deformable Objects</a> found
	 * <a href="http://stackoverflow.com/questions/5928725/hashing-2d-3d-and-nd-vectors">here</a>.<br>
	 * Hash table size is 700001. The higher value, the more precision (works most efficiently if it's a prime number).
	 */
	private static int getVectorHash(float x, float y, float z) {
		long xIntBits = Float.floatToIntBits(x);
		long yIntBits = Float.floatToIntBits(y);
		long zIntBits = Float.floatToIntBits(z);
		return (int) ((xIntBits * 73856093 ^ yIntBits * 19349669 ^ zIntBits * 83492791) % 700001);
	}
}
