package lk.swiftlogistics.order.proof;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Looks into a file from outside before we save it. The name and the type of the file come from the sender
 * and can be wrong, so only the content counts.
 */
final class PictureCheck {

    static final int MAX_BYTES = 500 * 1024;
    /** In pixels. The website sends at most 1280. */
    static final int MAX_SIDE = 2000;

    private static final Logger log = LoggerFactory.getLogger(PictureCheck.class);
    /** The names come from ImageIO. */
    private static final Map<String, String> ALLOWED = Map.of("JPEG", "image/jpeg", "png", "image/png");

    private PictureCheck() {
    }

    /** Reads only one byte more than allowed. So a very big file never fills our memory. */
    static Picture read(InputStream file) {
        byte[] content;
        try {
            content = file.readNBytes(MAX_BYTES + 1);
        } catch (IOException exception) {
            // For example, the phone has lost its network in the middle of the picture.
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The picture did not arrive completely", exception);
        }
        if (content.length > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "The picture has more than 500 KB");
        }
        return new Picture(typeOf(content), content);
    }

    /** A broken file can also give a RuntimeException. */
    private static String typeOf(byte[] content) {
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
            return open(input);
        } catch (IOException | RuntimeException exception) {
            log.info("A picture is refused: {}", exception.toString());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only a JPEG or PNG picture with at most 2000 x 2000 pixels is possible", exception);
        }
    }

    /** First the size, because it stands at the beginning of the file. A small file can become a huge picture. */
    private static String open(ImageInputStream input) throws IOException {
        ImageReader reader = ImageIO.getImageReaders(input).next();
        try {
            String type = ALLOWED.get(reader.getFormatName());
            if (type == null) {
                throw new IOException("The format is " + reader.getFormatName());
            }
            reader.setInput(input, true, true);
            if (reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE) {
                throw new IOException("It has " + reader.getWidth(0) + " x " + reader.getHeight(0) + " pixels");
            }
            reader.read(0);
            return type;
        } finally {
            reader.dispose();
        }
    }
}
