package com.example.E_commerce.cloudinary;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.cloudinary.Cloudinary;
import com.example.E_commerce.exception.CloudinaryException;

@Service
public class CloudinaryService {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryService.class);
    private static final String NOT_CONFIGURED_MESSAGE =
        "Cloudinary is not configured: set CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY and CLOUDINARY_API_SECRET";

    private final CloudinaryProperties properties;
    private volatile Cloudinary cloudinary;

    public CloudinaryService(CloudinaryProperties properties){
        this.properties = properties;
    }

    public CloudinaryUploadResult upload(MultipartFile file){
        if(file == null || file.isEmpty()){
            throw new CloudinaryException("Image file is required");
        }

        String contentType = file.getContentType();
        if(contentType == null || !contentType.startsWith("image/")){
            throw new CloudinaryException("Only image files are allowed");
        }

        Map<String, Object> options = new HashMap<>();
        options.put("resource_type", "image");
        String folder = properties.getFolder();
        if(folder != null && !folder.isBlank()){
            options.put("folder", folder);
        }

        try {
            Map<?, ?> result = client().uploader().upload(file.getBytes(), options);
            Object secureUrl = result.get("secure_url");
            Object publicId = result.get("public_id");

            if(secureUrl == null || publicId == null){
                throw new CloudinaryException("Cloudinary did not return an image URL");
            }

            return new CloudinaryUploadResult(secureUrl.toString(), publicId.toString());
        } catch(IOException exception){
            throw new CloudinaryException("Failed to read the uploaded image");
        } catch(CloudinaryException exception){
            throw exception;
        } catch(Exception exception){
            throw new CloudinaryException("Cloudinary upload failed: " + exception.getMessage());
        }
    }

    public void delete(String publicId){
        if(publicId == null || publicId.isBlank()){
            return;
        }

        Map<String, Object> options = new HashMap<>();
        options.put("resource_type", "image");
        options.put("invalidate", true);

        try {
            client().uploader().destroy(publicId, options);
        } catch(CloudinaryException exception){
            throw exception;
        } catch(Exception exception){
            throw new CloudinaryException("Cloudinary delete failed: " + exception.getMessage());
        }
    }

    public void deleteQuietly(String publicId){
        if(publicId == null || publicId.isBlank()){
            return;
        }

        try {
            delete(publicId);
        } catch(RuntimeException exception){
            log.warn("Failed to delete Cloudinary asset {}", publicId, exception);
        }
    }

    private Cloudinary client(){
        String cloudName = properties.getCloudName();
        String apiKey = properties.getApiKey();
        String apiSecret = properties.getApiSecret();

        if(isBlank(cloudName) || isBlank(apiKey) || isBlank(apiSecret)){
            throw new CloudinaryException(NOT_CONFIGURED_MESSAGE);
        }

        Cloudinary current = cloudinary;
        if(current == null){
            synchronized(this){
                current = cloudinary;
                if(current == null){
                    Map<String, Object> config = new HashMap<>();
                    config.put("cloud_name", cloudName);
                    config.put("api_key", apiKey);
                    config.put("api_secret", apiSecret);
                    config.put("secure", true);

                    current = new Cloudinary(config);
                    cloudinary = current;
                }
            }
        }

        return current;
    }

    private boolean isBlank(String value){
        return value == null || value.isBlank();
    }
}
