package io.github.teggr.storybook.tonies.internal.toniebox.beans.toniebox;

public class Household {
    private String id;
    private String name;
    private String image;
    private boolean foreignCreativeTonieContent;
    private String access;
    private boolean canLeave;
    private String ownerName;

    public Household() {
    }

    public String getId() {
        return this.id;
    }

    public String getName() {
        return this.name;
    }

    public String getImage() {
        return this.image;
    }

    public boolean isForeignCreativeTonieContent() {
        return this.foreignCreativeTonieContent;
    }

    public String getAccess() {
        return this.access;
    }

    public boolean isCanLeave() {
        return this.canLeave;
    }

    public String getOwnerName() {
        return this.ownerName;
    }

    public void setId(String id) {
        this.id = id;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setImage(String image) {
        this.image = image;
    }

    public void setForeignCreativeTonieContent(boolean foreignCreativeTonieContent) {
        this.foreignCreativeTonieContent = foreignCreativeTonieContent;
    }

    public void setAccess(String access) {
        this.access = access;
    }

    public void setCanLeave(boolean canLeave) {
        this.canLeave = canLeave;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) return true;
        if (!(o instanceof Household)) return false;
        Household other = (Household) o;
        if (!other.canEqual((Object) this)) return false;
        if (this.isForeignCreativeTonieContent() != other.isForeignCreativeTonieContent()) return false;
        if (this.isCanLeave() != other.isCanLeave()) return false;
        Object this$id = this.getId();
        Object other$id = other.getId();
        if (this$id == null ? other$id != null : !this$id.equals(other$id)) return false;
        Object this$name = this.getName();
        Object other$name = other.getName();
        if (this$name == null ? other$name != null : !this$name.equals(other$name)) return false;
        Object this$image = this.getImage();
        Object other$image = other.getImage();
        if (this$image == null ? other$image != null : !this$image.equals(other$image)) return false;
        Object this$access = this.getAccess();
        Object other$access = other.getAccess();
        if (this$access == null ? other$access != null : !this$access.equals(other$access)) return false;
        Object this$ownerName = this.getOwnerName();
        Object other$ownerName = other.getOwnerName();
        if (this$ownerName == null ? other$ownerName != null : !this$ownerName.equals(other$ownerName)) return false;
        return true;
    }

    protected boolean canEqual(Object other) {
        return other instanceof Household;
    }

    @Override
    public int hashCode() {
        int PRIME = 59;
        int result = 1;
        result = result * PRIME + (this.isForeignCreativeTonieContent() ? 79 : 97);
        result = result * PRIME + (this.isCanLeave() ? 79 : 97);
        Object $id = this.getId();
        result = result * PRIME + ($id == null ? 43 : $id.hashCode());
        Object $name = this.getName();
        result = result * PRIME + ($name == null ? 43 : $name.hashCode());
        Object $image = this.getImage();
        result = result * PRIME + ($image == null ? 43 : $image.hashCode());
        Object $access = this.getAccess();
        result = result * PRIME + ($access == null ? 43 : $access.hashCode());
        Object $ownerName = this.getOwnerName();
        result = result * PRIME + ($ownerName == null ? 43 : $ownerName.hashCode());
        return result;
    }

    @Override
    public String toString() {
        return "Household(id=" + this.getId() + ", name=" + this.getName() + ", image=" + this.getImage() + ", foreignCreativeTonieContent=" + this.isForeignCreativeTonieContent() + ", access=" + this.getAccess() + ", canLeave=" + this.isCanLeave() + ", ownerName=" + this.getOwnerName() + ")";
    }
}
