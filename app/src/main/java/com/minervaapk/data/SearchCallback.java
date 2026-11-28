package com.minervaapk.data;

import java.util.List;

public interface SearchCallback {
    void onSuccess(List<Work> works);
    void onError(String message);
}
