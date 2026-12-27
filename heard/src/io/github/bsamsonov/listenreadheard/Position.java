package io.github.bsamsonov.listenreadheard;

public final class Position implements Comparable<Position> {
    public final int block, offset;

    public Position(int block, int offset) {
        this.block = block;
        this.offset = offset;
    }

    @Override
    public int compareTo(Position other) {
        int order = Integer.compare(block, other.block);
        return order == 0 ? Integer.compare(offset, other.offset) : order;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Position position && block == position.block && offset == position.offset;
    }

    @Override
    public int hashCode() {
        return 31 * block + offset;
    }

    @Override
    public String toString() {
        return block + ":" + offset;
    }
}
