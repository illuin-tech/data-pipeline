package tech.illuin.pipeline.step.result;

/**
 * @param position the rank of the result in its container
 * @param uid what the result is filed under
 * @param producer the item it was produced from, null when there is only the uid to go by
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
record Registration(
    int position,
    String uid,
    Item producer,
    Identity identity,
    ResultDescriptor<?> descriptor
) {
    Item asItem()
    {
        return new Item(this.descriptor.result().getClass(), this);
    }
}
