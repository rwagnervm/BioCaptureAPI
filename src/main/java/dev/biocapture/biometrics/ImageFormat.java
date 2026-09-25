package dev.biocapture.biometrics;

public enum ImageFormat {
    PNG("png"),
    WSQ("wsq");

    private final String databaseValue;

    ImageFormat(String databaseValue) {
        this.databaseValue = databaseValue;
    }

    public String databaseValue() {
        return databaseValue;
    }
}