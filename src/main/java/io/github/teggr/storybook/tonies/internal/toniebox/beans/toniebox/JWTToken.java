package io.github.teggr.storybook.tonies.internal.toniebox.beans.toniebox;

import com.fasterxml.jackson.annotation.JsonProperty;

public class JWTToken {
    @JsonProperty("access_token")
    private String accessToken;

    public JWTToken() {
    }

    public String getAccessToken() {
        return this.accessToken;
    }

    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) return true;
        if (!(o instanceof JWTToken)) return false;
        JWTToken other = (JWTToken) o;
        if (!other.canEqual((Object) this)) return false;
        Object this$accessToken = this.getAccessToken();
        Object other$accessToken = other.getAccessToken();
        if (this$accessToken == null ? other$accessToken != null : !this$accessToken.equals(other$accessToken)) return false;
        return true;
    }

    protected boolean canEqual(Object other) {
        return other instanceof JWTToken;
    }

    @Override
    public int hashCode() {
        int PRIME = 59;
        int result = 1;
        Object $accessToken = this.getAccessToken();
        result = result * PRIME + ($accessToken == null ? 43 : $accessToken.hashCode());
        return result;
    }

    @Override
    public String toString() {
        return "JWTToken(accessToken=" + this.getAccessToken() + ")";
    }
}
