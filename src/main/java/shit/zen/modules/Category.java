package shit.zen.modules;

public enum Category {
    COMBAT("Combat"),
    MOVEMENT("Movement"),
    PLAYER("Player"),
    RENDER("Render"),
    EXPLOIT("World"),
    WORLD("Misc"),
    MISC("Ghost");

    public String displayName;

    Category(String string2) {
        this.displayName = string2;
    }

    public static Category fromString(String string) {
        for (Category category : Category.values()) {
            if (!category.displayName.equalsIgnoreCase(string)) continue;
            return category;
        }
        return COMBAT;
    }
    /** Only the four categories that exist in Epsilon 26.2. */
    public static Category[] epsilonValues() {
        return new Category[] { COMBAT, PLAYER, MOVEMENT, RENDER };
    }
}