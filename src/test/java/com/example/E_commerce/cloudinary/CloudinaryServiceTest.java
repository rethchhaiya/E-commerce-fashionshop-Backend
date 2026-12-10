package com.example.E_commerce.cloudinary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import com.example.E_commerce.exception.CloudinaryException;

class CloudinaryServiceTest {

    private CloudinaryService service(){
        return new CloudinaryService(new CloudinaryProperties());
    }

    @Test
    void uploadRejectsEmptyFile(){
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", new byte[0]);

        CloudinaryException exception = assertThrows(CloudinaryException.class, () -> service().upload(file));

        assertEquals("Image file is required", exception.getMessage());
    }

    @Test
    void uploadRejectsNonImageContentType(){
        MockMultipartFile file = new MockMultipartFile("file", "notes.txt", "text/plain", "hello".getBytes());

        CloudinaryException exception = assertThrows(CloudinaryException.class, () -> service().upload(file));

        assertEquals("Only image files are allowed", exception.getMessage());
    }

    @Test
    void uploadFailsClearlyWhenNotConfigured(){
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", new byte[]{1, 2, 3});

        CloudinaryException exception = assertThrows(CloudinaryException.class, () -> service().upload(file));

        assertEquals(true, exception.getMessage().startsWith("Cloudinary is not configured"));
    }

    @Test
    void deleteIsNoOpForBlankPublicId(){
        service().delete(null);
        service().delete("  ");
    }
}
