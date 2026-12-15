package io.github.teggr.storybook.tonies.internal.toniebox.beans.amazon;

public class RequestBean {
	private String url;
	private FieldsBean fields;

	public RequestBean() {
	}

	public String getUrl() {
		return this.url;
	}

	public FieldsBean getFields() {
		return this.fields;
	}

	public void setUrl(String url) {
		this.url = url;
	}

	public void setFields(FieldsBean fields) {
		this.fields = fields;
	}

	@Override
	public boolean equals(Object o) {
		if (o == this) return true;
		if (!(o instanceof RequestBean)) return false;
		RequestBean other = (RequestBean) o;
		if (!other.canEqual((Object) this)) return false;
		Object this$url = this.getUrl();
		Object other$url = other.getUrl();
		if (this$url == null ? other$url != null : !this$url.equals(other$url)) return false;
		Object this$fields = this.getFields();
		Object other$fields = other.getFields();
		if (this$fields == null ? other$fields != null : !this$fields.equals(other$fields)) return false;
		return true;
	}

	protected boolean canEqual(Object other) {
		return other instanceof RequestBean;
	}

	@Override
	public int hashCode() {
		int PRIME = 59;
		int result = 1;
		Object $url = this.getUrl();
		result = result * PRIME + ($url == null ? 43 : $url.hashCode());
		Object $fields = this.getFields();
		result = result * PRIME + ($fields == null ? 43 : $fields.hashCode());
		return result;
	}

	@Override
	public String toString() {
		return "RequestBean(url=" + this.getUrl() + ", fields=" + this.getFields() + ")";
	}
}
