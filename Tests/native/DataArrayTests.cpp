#include "Sexy.TodLib/DataArray.h"

#include <bit>
#include <cstdio>
#include <cstdlib>
#include <stdexcept>

namespace
{
void Require(bool condition)
{
	if (!condition)
		std::abort();
}

struct Item
{
	int value = 17;
};

struct ByteItem
{
	char value;
};

struct ThrowingItem
{
	ThrowingItem() { throw std::runtime_error("constructor"); }
};

struct ReentrantItem
{
	static inline DataArray<ReentrantItem>* sPool = nullptr;
	static inline bool sFailAfterAllocating = false;

	ReentrantItem()
	{
		if (sFailAfterAllocating)
		{
			sFailAfterAllocating = false;
			Require(sPool->DataArrayAlloc() != nullptr);
			throw std::runtime_error("constructor after reentrant allocation");
		}
	}
};

template <typename T>
struct OldSlot
{
	T item;
	unsigned int id;
};

template <typename T>
void CheckLayout()
{
	using Slot = typename DataArray<T>::DataArrayItem;
	struct OldPoolHeader
	{
		Slot* block;
		unsigned int used, capacity, freeHead, size, nextKey;
		DataArrayKind kind;
	};
	static_assert(sizeof(Slot) == sizeof(OldSlot<T>));
	static_assert(alignof(Slot) == alignof(OldSlot<T>));
	static_assert(offsetof(Slot, mIndex) == offsetof(OldSlot<T>, id));
	static_assert(offsetof(Slot, mGeneration) == offsetof(Slot, mIndex) + 2);
	static_assert(sizeof(DataArray<T>) == sizeof(OldPoolHeader));
	static_assert(offsetof(DataArray<T>, mFreeSlots) == offsetof(OldPoolHeader, kind));
}
}

int main()
{
	CheckLayout<Item>();
	CheckLayout<ByteItem>();
	static_assert(std::endian::native == std::endian::little);
	DataArray<Item> pool;
	pool.DataArrayInitialize(8);
	Item* first = pool.DataArrayAlloc();
	Item* second = pool.DataArrayAlloc();
	const unsigned int firstID = pool.DataArrayGetID(first);
	const unsigned int secondID = pool.DataArrayGetID(second);
	Require(firstID == (1001U << 16));
	Require(secondID == ((1002U << 16) | 1U));
	unsigned int bytes;
	std::memcpy(&bytes, &pool.mBlock[1].mIndex, sizeof(bytes));
	Require(bytes == secondID);
	pool.DataArrayFree(first);
	Require(pool.DataArrayTryToGet(firstID) == nullptr);
	Require(pool.LegacyFreeHead() == 0 && pool.mBlock[0].mGeneration == 0);
	Item* reused = pool.DataArrayAlloc();
	Require(reused == first && reused->value == 17);
	Require(pool.DataArrayGetID(reused) == (1003U << 16));
	Item* current = nullptr;
	Require(pool.IterateNext(current) && current == reused);
	Require(pool.IterateNext(current) && current == second);
	Require(!pool.IterateNext(current));
	pool.mNextKey = 65535;
	Item* lastGeneration = pool.DataArrayAlloc();
	Require(pool.DataArrayGetID(lastGeneration) == 0xffff0002U);
	Require(pool.mNextKey == 1);
	Item* wrapped = pool.DataArrayAlloc();
	Require(pool.DataArrayGetID(wrapped) == 0x00010003U);

	pool.DataArrayFreeAll();
	pool.mMaxUsedCount = 3;
	pool.mSize = 2;
	Require(pool.DataArrayPrepareItemForLoad(0, 0x12340000U) != nullptr);
	Require(pool.DataArrayPrepareItemForLoad(1, 3U) == nullptr);
	Require(pool.DataArrayPrepareItemForLoad(2, 0xabcd0002U) != nullptr);
	Require(pool.mBlock[0].PackedID() == 0x12340000U);
	Require(pool.mBlock[1].PackedID() == 3U);
	Require(pool.mBlock[2].PackedID() == 0xabcd0002U);
	pool.DataArrayRepairAfterFailedLoad();
	Require(pool.mSize == 2 && pool.LegacyFreeHead() == 1);
	Require(pool.mBlock[1].PackedID() == 3U);
	Require(pool.DataArrayAlloc() == &pool.mBlock[1].mItem);
	pool.DataArrayFreeAll();

	pool.mMaxUsedCount = 5;
	pool.mSize = 2;
	Require(pool.DataArrayPrepareItemForLoad(0, 0x12340000U) != nullptr);
	Require(pool.DataArrayPrepareItemForLoad(1, 4) == nullptr);
	Require(pool.DataArrayPrepareItemForLoad(2, 1) == nullptr);
	Require(pool.DataArrayPrepareItemForLoad(3, 0x12350003U) != nullptr);
	Require(pool.DataArrayPrepareItemForLoad(4, 5) == nullptr);
	pool.DataArrayRestoreFreeStack(2);
	const auto freeSlots = pool.FreeSlots();
	Require(freeSlots.size() == 3 && freeSlots[0] == 4 && freeSlots[1] == 1 && freeSlots[2] == 2);
	Require(pool.DataArrayAlloc() == &pool.mBlock[2].mItem);
	Require(pool.DataArrayAlloc() == &pool.mBlock[1].mItem);
	Require(pool.DataArrayAlloc() == &pool.mBlock[4].mItem);
	Require(pool.DataArrayAlloc() == &pool.mBlock[5].mItem);
	pool.DataArrayFreeAll();

	DataArray<ThrowingItem> throwing;
	throwing.DataArrayInitialize(2);
	try
	{
		throwing.DataArrayAlloc();
		std::abort();
	}
	catch (const std::runtime_error&)
	{
		Require(throwing.mSize == 0 && throwing.mMaxUsedCount == 0);
		Require(throwing.mBlock[0].PackedID() == 0);
	}

	DataArray<ReentrantItem> reentrant;
	reentrant.DataArrayInitialize(3);
	ReentrantItem::sPool = &reentrant;
	ReentrantItem::sFailAfterAllocating = true;
	try
	{
		reentrant.DataArrayAlloc();
		std::abort();
	}
	catch (const std::runtime_error&)
	{
		Require(reentrant.mSize == 1 && reentrant.mMaxUsedCount == 2 && reentrant.LegacyFreeHead() == 0);
		Require(reentrant.DataArrayAlloc() == &reentrant.mBlock[0].mItem);
	}
	std::puts("PASS: layouts, IDs, generation wrap, LIFO, legacy load and reentrant failed construction");
}
