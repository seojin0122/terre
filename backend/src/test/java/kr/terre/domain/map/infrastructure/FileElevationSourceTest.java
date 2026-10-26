package kr.terre.domain.map.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import kr.terre.domain.map.model.DemTile;
import kr.terre.domain.map.model.ElevationSourceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileElevationSourceTest {

	@TempDir
	Path temp;

	@Test
	void 실제_PNG를_다시_인코딩하지_않고_바이트_그대로_읽는다() throws Exception {
		Path root = temp.resolve("dem");
		byte[] expected = png(DemTile.SIZE, DemTile.SIZE, (128 << 16) | (123 << 8) | 128);
		Path file = tileFile(root, expected);

		DemTile result = new FileElevationSource(root.toString()).tile(DemTile.coordinates(0, 0, 0));

		assertThat(result.dataPresent()).isTrue();
		assertThat(result.data()).isEqualTo(expected);
		assertThat(Files.readAllBytes(file)).isEqualTo(expected);
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(result.data()));
		int rgb = image.getRGB(0, 0);
		double elevation = ((rgb >> 16) & 255) * 256 + ((rgb >> 8) & 255) + (rgb & 255) / 256.0 - 32768;
		assertThat(elevation).isEqualTo(123.5);
	}

	@Test
	void 없는_폴더를_만들지_않고_모든_픽셀이_0m인_RGB_PNG를_준다() throws Exception {
		Path root = temp.resolve("missing");

		DemTile result = new FileElevationSource(root.toString()).tile(DemTile.coordinates(0, 0, 0));

		assertThat(root).doesNotExist();
		assertFlat(result);
	}

	@Test
	void 빈_폴더에_없는_파일도_0m_타일로_채우고_파일을_쓰지_않는다() throws Exception {
		Path root = Files.createDirectory(temp.resolve("dem"));

		DemTile result = new FileElevationSource(root.toString()).tile(DemTile.coordinates(12, 4095, 4095));

		assertFlat(result);
		try (var files = Files.list(root)) {
			assertThat(files).isEmpty();
		}
	}

	@Test
	void 누락_응답_뒤에_파일이_배치되면_다음_조회에서_실자료를_준다() throws Exception {
		Path root = Files.createDirectory(temp.resolve("dem"));
		FileElevationSource source = new FileElevationSource(root.toString());
		assertThat(source.tile(DemTile.coordinates(0, 0, 0)).dataPresent()).isFalse();
		byte[] expected = png(DemTile.SIZE, DemTile.SIZE, 128 << 16);
		tileFile(root, expected);

		assertThat(source.tile(DemTile.coordinates(0, 0, 0)).data()).isEqualTo(expected);
		assertThat(source.tile(DemTile.coordinates(0, 0, 0)).dataPresent()).isTrue();
	}

	@Test
	void 루트가_파일이면_자료_누락으로_숨기지_않고_읽기_장애로_알린다() throws Exception {
		Path root = Files.write(temp.resolve("dem"), new byte[] { 1 });

		assertReadFailure(root);
	}

	@Test
	void 타일_경로가_폴더이면_읽기_장애로_알린다() throws Exception {
		Path root = temp.resolve("dem");
		Files.createDirectories(root.resolve("0/0/0.png"));

		assertReadFailure(root);
	}

	@Test
	void 파일_크기_상한을_넘으면_읽기_장애로_알린다() throws Exception {
		Path root = temp.resolve("dem");
		tileFile(root, new byte[FileElevationSource.MAX_PNG_BYTES + 1]);

		assertReadFailure(root);
	}

	@Test
	void PNG가_아닌_파일은_읽기_장애로_알린다() throws Exception {
		Path root = temp.resolve("dem");
		tileFile(root, new byte[] { 1, 2, 3, 4 });

		assertReadFailure(root);
	}

	@Test
	void PNG가_중간에_잘렸으면_읽기_장애로_알린다() throws Exception {
		Path root = temp.resolve("dem");
		byte[] image = png(DemTile.SIZE, DemTile.SIZE, 128 << 16);
		tileFile(root, Arrays.copyOf(image, image.length / 2));

		assertReadFailure(root);
	}

	@Test
	void PNG_가로세로가_타일_크기와_다르면_읽기_장애로_알린다() throws Exception {
		Path root = temp.resolve("dem");
		tileFile(root, png(257, 256, 128 << 16));

		assertReadFailure(root);
	}

	@Test
	void 회색조_PNG는_Terrarium_RGB_자료로_제공하지_않는다() throws Exception {
		Path root = temp.resolve("dem");
		BufferedImage image = new BufferedImage(DemTile.SIZE, DemTile.SIZE, BufferedImage.TYPE_BYTE_GRAY);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(image, "png", output);
		tileFile(root, output.toByteArray());

		assertReadFailure(root);
	}

	@Test
	void 파일_심볼릭_링크가_루트_밖을_가리키면_읽지_않는다() throws Exception {
		Path root = temp.resolve("dem");
		Files.createDirectories(root.resolve("0/0"));
		Path outside = Files.write(temp.resolve("outside.png"), png(DemTile.SIZE, DemTile.SIZE, 128 << 16));
		assumeTrue(symbolicLink(root.resolve("0/0/0.png"), outside), "심볼릭 링크 생성 권한이 필요합니다.");

		assertReadFailure(root);
	}

	@Test
	void 부모_폴더_심볼릭_링크가_루트_밖을_가리키면_읽지_않는다() throws Exception {
		Path root = Files.createDirectory(temp.resolve("dem"));
		Path outside = Files.createDirectories(temp.resolve("outside/0"));
		Files.write(outside.resolve("0.png"), png(DemTile.SIZE, DemTile.SIZE, 128 << 16));
		assumeTrue(symbolicLink(root.resolve("0"), outside.getParent()), "심볼릭 링크 생성 권한이 필요합니다.");

		assertReadFailure(root);
	}

	private static void assertReadFailure(Path root) {
		FileElevationSource source = new FileElevationSource(root.toString());
		assertThatThrownBy(() -> source.tile(DemTile.coordinates(0, 0, 0)))
				.isInstanceOf(ElevationSourceException.class).hasMessage("고도 타일을 읽지 못했습니다.");
	}

	private static void assertFlat(DemTile result) throws IOException {
		assertThat(result.dataPresent()).isFalse();
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(result.data()));
		assertThat(image.getWidth()).isEqualTo(DemTile.SIZE);
		assertThat(image.getHeight()).isEqualTo(DemTile.SIZE);
		assertThat(image.getColorModel().getNumColorComponents()).isEqualTo(3);
		for (int y = 0; y < DemTile.SIZE; y++) {
			for (int x = 0; x < DemTile.SIZE; x++) {
				if ((image.getRGB(x, y) & 0xffffff) != (128 << 16)) {
					throw new AssertionError("0m가 아닌 픽셀이 있습니다.");
				}
			}
		}
	}

	private static Path tileFile(Path root, byte[] data) throws IOException {
		Path folder = Files.createDirectories(root.resolve("0/0"));
		return Files.write(folder.resolve("0.png"), data);
	}

	private static byte[] png(int width, int height, int rgb) throws IOException {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				image.setRGB(x, y, rgb);
			}
		}
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(image, "png", output);
		return output.toByteArray();
	}

	private static boolean symbolicLink(Path link, Path target) {
		try {
			Files.createSymbolicLink(link, target);
			return true;
		} catch (IOException | UnsupportedOperationException | SecurityException e) {
			return false;
		}
	}
}
