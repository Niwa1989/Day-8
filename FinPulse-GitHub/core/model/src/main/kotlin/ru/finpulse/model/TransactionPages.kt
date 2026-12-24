package ru.finpulse.model
interface TransactionPages { fun pages(query:Query):kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Transaction>> }
