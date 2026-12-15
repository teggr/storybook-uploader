package io.github.teggr.storybook.uploads;

import org.springframework.web.multipart.MultipartFile;

public interface FileUploads {

    io.github.teggr.storybook.library.Audio importAudio(MultipartFile part) throws Exception;

}