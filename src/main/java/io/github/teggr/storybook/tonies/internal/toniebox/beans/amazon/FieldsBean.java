package io.github.teggr.storybook.tonies.internal.toniebox.beans.amazon;

import com.fasterxml.jackson.annotation.JsonProperty;

public class FieldsBean {
	private String key;
	private String policy;
	@JsonProperty("x-amz-algorithm")
	private String xAmzAlgorithm;
	@JsonProperty("x-amz-credential")
	private String xAmzCredential;
	@JsonProperty("x-amz-date")
	private String xAmzDate;
	@JsonProperty("x-amz-signature")
	private String xAmzSignature;
	@JsonProperty("x-amz-security-token")
	private String xAmzSecurityToken;

	public FieldsBean() {
	}

	public String getKey() {
		return this.key;
	}

	public String getPolicy() {
		return this.policy;
	}

	public String getXAmzAlgorithm() {
		return this.xAmzAlgorithm;
	}

	public String getXAmzCredential() {
		return this.xAmzCredential;
	}

	public String getXAmzDate() {
		return this.xAmzDate;
	}

	public String getXAmzSignature() {
		return this.xAmzSignature;
	}

	public String getXAmzSecurityToken() {
		return this.xAmzSecurityToken;
	}

	public void setKey(String key) {
		this.key = key;
	}

	public void setPolicy(String policy) {
		this.policy = policy;
	}

	public void setXAmzAlgorithm(String xAmzAlgorithm) {
		this.xAmzAlgorithm = xAmzAlgorithm;
	}

	public void setXAmzCredential(String xAmzCredential) {
		this.xAmzCredential = xAmzCredential;
	}

	public void setXAmzDate(String xAmzDate) {
		this.xAmzDate = xAmzDate;
	}

	public void setXAmzSignature(String xAmzSignature) {
		this.xAmzSignature = xAmzSignature;
	}

	public void setXAmzSecurityToken(String xAmzSecurityToken) {
		this.xAmzSecurityToken = xAmzSecurityToken;
	}

	@Override
	public boolean equals(Object o) {
		if (o == this) return true;
		if (!(o instanceof FieldsBean)) return false;
		FieldsBean other = (FieldsBean) o;
		if (!other.canEqual((Object) this)) return false;
		Object this$key = this.getKey();
		Object other$key = other.getKey();
		if (this$key == null ? other$key != null : !this$key.equals(other$key)) return false;
		Object this$policy = this.getPolicy();
		Object other$policy = other.getPolicy();
		if (this$policy == null ? other$policy != null : !this$policy.equals(other$policy)) return false;
		Object this$xAmzAlgorithm = this.getXAmzAlgorithm();
		Object other$xAmzAlgorithm = other.getXAmzAlgorithm();
		if (this$xAmzAlgorithm == null ? other$xAmzAlgorithm != null : !this$xAmzAlgorithm.equals(other$xAmzAlgorithm)) return false;
		Object this$xAmzCredential = this.getXAmzCredential();
		Object other$xAmzCredential = other.getXAmzCredential();
		if (this$xAmzCredential == null ? other$xAmzCredential != null : !this$xAmzCredential.equals(other$xAmzCredential)) return false;
		Object this$xAmzDate = this.getXAmzDate();
		Object other$xAmzDate = other.getXAmzDate();
		if (this$xAmzDate == null ? other$xAmzDate != null : !this$xAmzDate.equals(other$xAmzDate)) return false;
		Object this$xAmzSignature = this.getXAmzSignature();
		Object other$xAmzSignature = other.getXAmzSignature();
		if (this$xAmzSignature == null ? other$xAmzSignature != null : !this$xAmzSignature.equals(other$xAmzSignature)) return false;
		Object this$xAmzSecurityToken = this.getXAmzSecurityToken();
		Object other$xAmzSecurityToken = other.getXAmzSecurityToken();
		if (this$xAmzSecurityToken == null ? other$xAmzSecurityToken != null : !this$xAmzSecurityToken.equals(other$xAmzSecurityToken)) return false;
		return true;
	}

	protected boolean canEqual(Object other) {
		return other instanceof FieldsBean;
	}

	@Override
	public int hashCode() {
		int PRIME = 59;
		int result = 1;
		Object $key = this.getKey();
		result = result * PRIME + ($key == null ? 43 : $key.hashCode());
		Object $policy = this.getPolicy();
		result = result * PRIME + ($policy == null ? 43 : $policy.hashCode());
		Object $xAmzAlgorithm = this.getXAmzAlgorithm();
		result = result * PRIME + ($xAmzAlgorithm == null ? 43 : $xAmzAlgorithm.hashCode());
		Object $xAmzCredential = this.getXAmzCredential();
		result = result * PRIME + ($xAmzCredential == null ? 43 : $xAmzCredential.hashCode());
		Object $xAmzDate = this.getXAmzDate();
		result = result * PRIME + ($xAmzDate == null ? 43 : $xAmzDate.hashCode());
		Object $xAmzSignature = this.getXAmzSignature();
		result = result * PRIME + ($xAmzSignature == null ? 43 : $xAmzSignature.hashCode());
		Object $xAmzSecurityToken = this.getXAmzSecurityToken();
		result = result * PRIME + ($xAmzSecurityToken == null ? 43 : $xAmzSecurityToken.hashCode());
		return result;
	}

	@Override
	public String toString() {
		return "FieldsBean(key=" + this.getKey() + ", policy=" + this.getPolicy() + ", xAmzAlgorithm=" + this.getXAmzAlgorithm() + ", xAmzCredential=" + this.getXAmzCredential() + ", xAmzDate=" + this.getXAmzDate() + ", xAmzSignature=" + this.getXAmzSignature() + ", xAmzSecurityToken=" + this.getXAmzSecurityToken() + ")";
	}
}
