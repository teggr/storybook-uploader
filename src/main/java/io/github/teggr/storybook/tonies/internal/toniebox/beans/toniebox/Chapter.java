package io.github.teggr.storybook.tonies.internal.toniebox.beans.toniebox;

public class Chapter {
	private String id;
	private String file;
	private String title;
	private float seconds;
	private boolean transcoding;

	public Chapter() {
	}

	public String getId() {
		return this.id;
	}

	public String getFile() {
		return this.file;
	}

	public String getTitle() {
		return this.title;
	}

	public float getSeconds() {
		return this.seconds;
	}

	public boolean isTranscoding() {
		return this.transcoding;
	}

	public void setId(String id) {
		this.id = id;
	}

	public void setFile(String file) {
		this.file = file;
	}

	public void setTitle(String title) {
		this.title = title;
	}

	public void setSeconds(float seconds) {
		this.seconds = seconds;
	}

	public void setTranscoding(boolean transcoding) {
		this.transcoding = transcoding;
	}

	@Override
	public boolean equals(Object o) {
		if (o == this) return true;
		if (!(o instanceof Chapter)) return false;
		Chapter other = (Chapter) o;
		if (!other.canEqual((Object) this)) return false;
		if (Float.compare(this.getSeconds(), other.getSeconds()) != 0) return false;
		if (this.isTranscoding() != other.isTranscoding()) return false;
		Object this$id = this.getId();
		Object other$id = other.getId();
		if (this$id == null ? other$id != null : !this$id.equals(other$id)) return false;
		Object this$file = this.getFile();
		Object other$file = other.getFile();
		if (this$file == null ? other$file != null : !this$file.equals(other$file)) return false;
		Object this$title = this.getTitle();
		Object other$title = other.getTitle();
		if (this$title == null ? other$title != null : !this$title.equals(other$title)) return false;
		return true;
	}

	protected boolean canEqual(Object other) {
		return other instanceof Chapter;
	}

	@Override
	public int hashCode() {
		int PRIME = 59;
		int result = 1;
		result = result * PRIME + Float.floatToIntBits(this.getSeconds());
		result = result * PRIME + (this.isTranscoding() ? 79 : 97);
		Object $id = this.getId();
		result = result * PRIME + ($id == null ? 43 : $id.hashCode());
		Object $file = this.getFile();
		result = result * PRIME + ($file == null ? 43 : $file.hashCode());
		Object $title = this.getTitle();
		result = result * PRIME + ($title == null ? 43 : $title.hashCode());
		return result;
	}

	@Override
	public String toString() {
		return "Chapter(id=" + this.getId() + ", file=" + this.getFile() + ", title=" + this.getTitle() + ", seconds=" + this.getSeconds() + ", transcoding=" + this.isTranscoding() + ")";
	}
}
