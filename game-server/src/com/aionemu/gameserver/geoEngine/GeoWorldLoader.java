package com.aionemu.gameserver.geoEngine;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferUShort;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.GameServerError;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.models.GeoMap;
import com.aionemu.gameserver.geoEngine.models.Terrain;
import com.aionemu.gameserver.geoEngine.models.TerrainHeightmap;
import com.aionemu.gameserver.geoEngine.models.TerrainMaterials;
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

	private record TerrainSource(Path path, long size, List<GeoMap> maps) {}
	record DecodedTerrain(TerrainHeightmap heightmap, TerrainMaterials materials) {}

	public static void load(Collection<GeoMap> maps) {
		CompletableFuture<Void> terrainLoader = GeoDataConfig.MODE == Mode.ON ? CompletableFuture.runAsync(() -> loadTerrains(maps)) : null;
		load(maps, loadMeshes());
		maps.parallelStream().forEach(GeoMap::indexMeshMaterials);
		if (terrainLoader != null)
			terrainLoader.join();
		// preload mesh collision data for responsive initial collision checks and predictable memory usage
		ThreadPoolManager.getInstance()
			.executeLongRunning(() -> maps.parallelStream().flatMap(m -> m.getGeometries().map(Geometry::getMesh)).distinct().forEach(Mesh::createCollisionData));
	}

	/**
	 * Loads heightmap and material data from PNG images and assigns it to all maps matching the file name.<br>
	 * Since terrain data is static, it is safe to share it between maps.
	 */
	private static void loadTerrains(Collection<GeoMap> maps) {
		loadTerrains(maps, GEO_DIR);
	}

	static void loadTerrains(Collection<GeoMap> maps, Path geoDir) {
		List<TerrainSource> sources = new ArrayList<>();
		try {
			Files.walkFileTree(geoDir, EnumSet.noneOf(FileVisitOption.class), 1, new SimpleFileVisitor<>() {
				@Override
				public FileVisitResult visitFile(Path path, BasicFileAttributes attr) {
					String fileName = path.getFileName().toString();
					if (!attr.isRegularFile() || !fileName.toLowerCase(Locale.ROOT).endsWith(".png"))
						return FileVisitResult.CONTINUE;
					Set<String> mapIds = Stream.of(fileName.split(",")).collect(Collectors.toSet());
					List<GeoMap> matchedMaps = new ArrayList<>();
					for (GeoMap map : maps) {
						if (mapIds.isEmpty())
							break;
						if (mapIds.removeIf(mapId -> mapId.startsWith(String.valueOf(map.getMapId()))))
							matchedMaps.add(map);
					}
					mapIds.forEach(mapId -> log.warn("{} of {} could not be associated with a map", mapId, path));
					if (!matchedMaps.isEmpty())
						sources.add(new TerrainSource(path, attr.size(), matchedMaps));
					return FileVisitResult.CONTINUE;
				}
			});
		} catch (IOException e) {
			throw new RuntimeException(e);
		}

		// decode largest PNGs first to avoid tail latency on smaller thread pools
		sources.sort(Comparator.comparingLong(TerrainSource::size).reversed());
		Map<GeoMap, Terrain> terrainByMap = new ConcurrentHashMap<>();
		sources.parallelStream().forEach(source -> {
			DecodedTerrain decoded = decodeTerrainPng(source.path());
			assignTerrainData(source.maps(), terrainByMap, decoded.heightmap(), decoded.materials());
		});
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

	private static void assignTerrainData(List<GeoMap> maps, Map<GeoMap, Terrain> terrainByMap, TerrainHeightmap heightmap, TerrainMaterials materials) {
		if (heightmap != null) {
			for (GeoMap map : maps)
				terrainByMap.computeIfAbsent(map, _ -> new Terrain()).setHeightmap(heightmap);
		} else if (materials != null) {
			for (GeoMap map : maps)
				terrainByMap.computeIfAbsent(map, _ -> new Terrain()).setMaterials(materials);
		}
	}

	static DecodedTerrain decodeTerrainPng(Path path) {
		byte[] file;
		try {
			file = Files.readAllBytes(path);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		DecodedTerrain decoded = tryDecodeDirectPng(file);
		if (decoded != null)
			return decoded;
		BufferedImage image;
		try {
			image = ImageIO.read(new ByteArrayInputStream(file));
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		if (image == null || image.getRaster().getNumBands() != 1)
			throw new IllegalArgumentException(path + " is not a supported terrain data format");
		return switch (image.getRaster().getDataBuffer()) {
			case DataBufferUShort hm -> new DecodedTerrain(TerrainHeightmap.from(hm.getData(), image.getWidth(), image.getHeight()), null);
			case DataBufferByte mat -> new DecodedTerrain(null, TerrainMaterials.from(mat.getData(), image.getWidth(), image.getHeight()));
			default -> throw new IllegalArgumentException(path + " is not a supported terrain data format");
		};
	}

	static DecodedTerrain tryDecodeDirectPng(byte[] file) {
		if (file.length < 33 || file[0] != (byte) 0x89 || file[1] != 'P' || file[2] != 'N' || file[3] != 'G'
			|| file[4] != '\r' || file[5] != '\n' || file[6] != 0x1A || file[7] != '\n'
			|| readIntBE(file, 8) != 13 || readIntBE(file, 12) != 0x49484452)
			return null;
		CRC32 crc = new CRC32();
		if (!verifyChunkCrc(crc, file, 12, 13))
			return null;
		int width = readIntBE(file, 16);
		int height = readIntBE(file, 20);
		int bitDepth = file[24] & 0xFF;
		int colorType = file[25] & 0xFF;
		int compression = file[26] & 0xFF;
		int filter = file[27] & 0xFF;
		int interlace = file[28] & 0xFF;
		boolean supported = width > 0 && height > 0 && compression == 0 && filter == 0 && interlace == 0
			&& ((colorType == 0 && (bitDepth == 8 || bitDepth == 16)) || (colorType == 3 && bitDepth == 8));
		if (!supported)
			return null;

		int bpp = bitDepth >> 3;
		long pixelCountLong = (long) width * height;
		long strideLong = (long) width * bpp;
		if (pixelCountLong > Integer.MAX_VALUE || strideLong + 1 > Integer.MAX_VALUE)
			return null;
		int pixelCount = (int) pixelCountLong;
		int stride = (int) strideLong;
		int rowBytes = stride + 1;
		byte[] curr = new byte[rowBytes];
		byte[] prev = new byte[rowBytes];
		short[] heights = bpp == 2 ? new short[pixelCount] : null;
		byte[] materials = bpp == 1 ? new byte[pixelCount] : null;

		Inflater inflater = new Inflater();
		try {
			int pos = 33;
			int row = 0;
			int rowPos = 0;
			boolean sawIend = false;
			while (pos + 12L <= file.length) {
				int len = readIntBE(file, pos);
				int type = readIntBE(file, pos + 4);
				int dataStart = pos + 8;
				if (len < 0 || dataStart + (long) len + 4 > file.length)
					return null;
				if (!verifyChunkCrc(crc, file, pos + 4, len))
					return null;
				pos = dataStart + len + 4;
				if (type == 0x49444154) {
					if (inflater.finished()) {
						if (len > 0)
							return null;
						continue;
					}
					inflater.setInput(file, dataStart, len);
					while (!inflater.finished()) {
						int n = row < height
							? inflater.inflate(curr, rowPos, rowBytes - rowPos)
							: inflater.inflate(curr, 0, 1);
						if (n > 0) {
							if (row == height)
								return null;
							rowPos += n;
							if (rowPos == rowBytes) {
								if (!unfilterRow(curr[0] & 0xFF, curr, row > 0 ? prev : null, stride, bpp))
									return null;
								int dst = row * width;
								if (heights != null) {
									for (int i = 0, src = 1; i < width; i++, src += 2)
										heights[dst + i] = (short) (((curr[src] & 0xFF) << 8) | (curr[src + 1] & 0xFF));
								} else {
									System.arraycopy(curr, 1, materials, dst, width);
								}
								byte[] tmp = prev;
								prev = curr;
								curr = tmp;
								row++;
								rowPos = 0;
							}
						} else if (inflater.needsInput() || inflater.needsDictionary()) {
							break;
						}
					}
					if (inflater.finished() && inflater.getRemaining() != 0)
						return null;
				} else if (type == 0x49454E44) {
					if (len != 0)
						return null;
					sawIend = true;
					break;
				}
			}
			if (!sawIend || row != height || rowPos != 0 || !inflater.finished())
				return null;
		} catch (DataFormatException e) {
			return null;
		} finally {
			inflater.end();
		}

		return heights != null
			? new DecodedTerrain(TerrainHeightmap.from(heights, width, height), null)
			: new DecodedTerrain(null, TerrainMaterials.from(materials, width, height));
	}

	private static boolean unfilterRow(int type, byte[] curr, byte[] prev, int len, int bpp) {
		switch (type) {
			case 0 -> {}
			case 1 -> {
				for (int i = 1 + bpp; i <= len; i++)
					curr[i] = (byte) (curr[i] + curr[i - bpp]);
			}
			case 2 -> {
				if (prev != null)
					for (int i = 1; i <= len; i++)
						curr[i] = (byte) (curr[i] + prev[i]);
			}
			case 3 -> {
				if (prev == null) {
					for (int i = 1 + bpp; i <= len; i++)
						curr[i] = (byte) (curr[i] + ((curr[i - bpp] & 0xFF) >>> 1));
				} else {
					for (int i = 1; i <= bpp; i++)
						curr[i] = (byte) (curr[i] + ((prev[i] & 0xFF) >>> 1));
					for (int i = 1 + bpp; i <= len; i++)
						curr[i] = (byte) (curr[i] + (((curr[i - bpp] & 0xFF) + (prev[i] & 0xFF)) >>> 1));
				}
			}
			case 4 -> {
				if (prev == null) {
					for (int i = 1 + bpp; i <= len; i++)
						curr[i] = (byte) (curr[i] + curr[i - bpp]);
				} else {
					for (int i = 1; i <= bpp; i++)
						curr[i] = (byte) (curr[i] + prev[i]);
					for (int i = 1 + bpp; i <= len; i++) {
						int a = curr[i - bpp] & 0xFF;
						int b = prev[i] & 0xFF;
						int c = prev[i - bpp] & 0xFF;
						int p = a + b - c;
						int pa = Math.abs(p - a);
						int pb = Math.abs(p - b);
						int pc = Math.abs(p - c);
						int pr = pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
						curr[i] = (byte) (curr[i] + pr);
					}
				}
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private static boolean verifyChunkCrc(CRC32 crc, byte[] file, int typeOffset, int dataLen) {
		crc.reset();
		crc.update(file, typeOffset, 4 + dataLen);
		return (int) crc.getValue() == readIntBE(file, typeOffset + 4 + dataLen);
	}

	private static int readIntBE(byte[] b, int o) {
		return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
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
			Vector3f loc = new Vector3f();
			Matrix3f matrix3f = new Matrix3f();
			Vector3f scaleBuf = new Vector3f();
			while (geo.hasRemaining()) {
				byte[] nameByte = new byte[geo.getShort() & 0xFFFF];
				geo.get(nameByte);
				String name = new String(nameByte);
				int entryCount = geo.getShort() & 0xFFFF;
				Node model = models.get(name);
				for (int n = 0; n < entryCount; n++) {
					loc.set(geo.getFloat(), geo.getFloat(), geo.getFloat());
					for (int i = 0; i < 3; i++)
						for (int j = 0; j < 3; j++)
							matrix3f.set(i, j, geo.getFloat());
					byte typeAndFlags = geo.get();
					byte type = (byte) (typeAndFlags & 0x7F);
					boolean unitScale = (typeAndFlags & 0x80) != 0; // scale (1, 1, 1) is not stored
					Vector3f scale = unitScale ? Vector3f.UNIT_XYZ : scaleBuf.set(geo.getFloat(), geo.getFloat(), geo.getFloat());
					short id = geo.getShort();
					byte level = geo.get();
					Node node = model;
					if (node != null) {
						if (type > 0) {
							DespawnableNode despawnableNode = isShield(node) ? new ShieldNode() : createDespawnableNode(type, id, level);
							despawnableNode.copyFrom(node);
							attachToMapAndRegisterMaterialMeshes(map, despawnableNode, matrix3f, loc, scale, 0);
							if (despawnableNode instanceof TownObjectNode townEntity) {
								// replicate client logic: find .cgfs for higher town levels or reuse current one
								for (int townLevel = level + 1; townLevel <= 5; townLevel++) {
									String townEntityName = name.replace("_01.cgf", "_0" + townLevel + ".cgf");
									Node townModel = models.get(townEntityName);
									if (townModel == null) {
										townEntity.addLevel(townLevel);
									} else {
										TownObjectNode townNode = new TownObjectNode(townEntity.getTownId(), (byte) townLevel);
										townNode.copyFrom(townModel);
										attachToMapAndRegisterMaterialMeshes(map, townNode, matrix3f, loc, scale, 0);
										townEntity = townNode;
									}
								}
							}
						} else {
							int childCount = node.getQuantity();
							for (int i = 0; i < childCount; i++)
								attachToMapAndRegisterMaterialMeshes(map, node.getChild(i).clone(), matrix3f, loc, scale, childCount == 1 ? 0 : i + 1);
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

	private static void attachToMapAndRegisterMaterialMeshes(GeoMap map, Spatial target, Matrix3f matrix3f, Vector3f loc, Vector3f scale, int childNumber) {
		target.setTransform(matrix3f, loc, scale);
		target.updateModelBound();
		map.attachChild(target);
		registerMaterialMeshes(target, map.getMapId(), childNumber);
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
			BoundingBox wb = geometry.computeWorldBound(new BoundingBox());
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
