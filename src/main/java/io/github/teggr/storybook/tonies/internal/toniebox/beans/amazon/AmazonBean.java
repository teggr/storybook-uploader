package io.github.teggr.storybook.tonies.internal.toniebox.beans.amazon;

public class AmazonBean {
	private String fileId;
	private RequestBean request;

	public AmazonBean() {
	}

	public String getFileId() {
		return this.fileId;
	}

	public RequestBean getRequest() {
		return this.request;
	}

	public void setFileId(String fileId) {
		this.fileId = fileId;
	}

	public void setRequest(RequestBean request) {
		this.request = request;
	}

	@Override
	public boolean equals(Object o) {
		if (o == this) return true;
		if (!(o instanceof AmazonBean)) return false;
		AmazonBean other = (AmazonBean) o;
		if (!other.canEqual((Object) this)) return false;
		Object this$fileId = this.getFileId();
		Object other$fileId = other.getFileId();
		if (this$fileId == null ? other$fileId != null : !this$fileId.equals(other$fileId)) return false;
		Object this$request = this.getRequest();
		Object other$request = other.getRequest();
		if (this$request == null ? other$request != null : !this$request.equals(other$request)) return false;
		return true;
	}

	protected boolean canEqual(Object other) {
		return other instanceof AmazonBean;
	}

	@Override
	public int hashCode() {
		int PRIME = 59;
		int result = 1;
		Object $fileId = this.getFileId();
		result = result * PRIME + ($fileId == null ? 43 : $fileId.hashCode());
		Object $request = this.getRequest();
		result = result * PRIME + ($request == null ? 43 : $request.hashCode());
		return result;
	}

	@Override
	public String toString() {
		return "AmazonBean(fileId=" + this.getFileId() + ", request=" + this.getRequest() + ")";
	}
}
