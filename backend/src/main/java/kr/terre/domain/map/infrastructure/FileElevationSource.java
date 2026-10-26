package kr.terre.domain.map.infrastructure;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import kr.terre.domain.map.model.DemTile;
import kr.terre.domain.map.model.ElevationSource;
import kr.terre.domain.map.model.ElevationSourceException;
import kr.terre.domain.map.model.TileCoords;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

/** 배치한 고도 PNG를 읽기만 하고 없는 칸은 0m 타일로 채운다. */
@Repository
public class FileElevationSource implements ElevationSource {

	// 256×256 PNG보다 넉넉한 상한으로 손상 파일의 무제한 메모리 사용을 막는다.
	static final int MAX_PNG_BYTES = 1024 * 1024;
	private static final int SEA_LEVEL_RGB = 128 << 16;

	private final Path dir;
	private final byte[] flat;

	public FileElevationSource(@Value("${terre.dem-dir}") String dir) {
		this.dir = Path.of(dir).toAbsolutePath().normalize();
		try {
			this.flat = flatTile();
		} catch (IOException e) {
			throw new ElevationSourceException(e);
		}
	}

	@Override
	public DemTile tile(TileCoords coords) {
		try {
			Path root = dir.toRealPath();
			if (!Files.readAttributes(root, BasicFileAttributes.class).isDirectory()) {
				throw new IOException("고도 타일 루트가 폴더가 아닙니다.");
			}
			Path tile = root.resolve(Integer.toString(coords.z())).resolve(Integer.toString(coords.x()))
					.resolve(coords.y() + ".png").toRealPath();
			if (!tile.startsWith(root)) {
				throw new IOException("고도 타일이 지정 폴더 밖을 가리킵니다.");
			}
			BasicFileAttributes attributes = Files.readAttributes(tile, BasicFileAttributes.class,
					LinkOption.NOFOLLOW_LINKS);
			if (!attributes.isRegularFile() || attributes.size() > MAX_PNG_BYTES) {
				throw new IOException("고도 타일 파일 형식이나 크기가 올바르지 않습니다.");
			}
			byte[] data;
			try (InputStream input = Files.newInputStream(tile, LinkOption.NOFOLLOW_LINKS)) {
				data = input.readNBytes(MAX_PNG_BYTES + 1);
			}
			if (data.length > MAX_PNG_BYTES) {
				throw new IOException("고도 타일 파일이 너무 큽니다.");
			}
			validatePng(data);
			return new DemTile(data, true);
		} catch (NoSuchFileException e) {
			return new DemTile(flat.clone(), false);
		} catch (IOException | SecurityException e) {
			throw new ElevationSourceException(e);
		}
	}

	private static void validatePng(byte[] data) throws IOException {
		Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
		if (!readers.hasNext()) {
			throw new IOException("PNG 읽기 기능을 사용할 수 없습니다.");
		}
		ImageReader reader = readers.next();
		try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
			reader.setInput(input, true, true);
			if (reader.getWidth(0) != DemTile.SIZE || reader.getHeight(0) != DemTile.SIZE) {
				throw new IOException("고도 타일의 가로·세로 크기가 올바르지 않습니다.");
			}
			BufferedImage image = reader.read(0);
			if (image.getColorModel().getNumColorComponents() != 3) {
				throw new IOException("고도 타일은 RGB 색상을 가져야 합니다.");
			}
		} catch (RuntimeException e) {
			throw new IOException("고도 타일 PNG를 해석하지 못했습니다.", e);
		} finally {
			reader.dispose();
		}
	}

	private static byte[] flatTile() throws IOException {
		BufferedImage image = new BufferedImage(DemTile.SIZE, DemTile.SIZE, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < DemTile.SIZE; y++) {
			for (int x = 0; x < DemTile.SIZE; x++) {
				image.setRGB(x, y, SEA_LEVEL_RGB);
			}
		}
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		if (!ImageIO.write(image, "png", output)) {
			throw new IOException("PNG 쓰기 기능을 사용할 수 없습니다.");
		}
		return output.toByteArray();
	}
}
