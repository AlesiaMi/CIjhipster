import { HttpHeaders } from '@angular/common/http';
import { Component, effect, inject, signal, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Data, ParamMap, Router, RouterLink } from '@angular/router';

import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { NgbModal } from '@ng-bootstrap/ng-bootstrap/modal';
import { NgbPagination } from '@ng-bootstrap/ng-bootstrap/pagination';
import { combineLatest, filter, map, tap } from 'rxjs';

import { DEFAULT_SORT_DATA, ITEMS_PER_PAGE, ITEM_DELETED_EVENT, PAGE_HEADER, SORT, TOTAL_COUNT_RESPONSE_HEADER } from 'app/config';
import { ManagerClientContextService } from 'app/core/manager/manager-client-context.service';
import { Alert, AlertError } from 'app/shared/alert';
import { FormatMediumDatetimePipe } from 'app/shared/date';
import { Filter, FilterOptions, IFilterOption, IFilterOptions } from 'app/shared/filter';
import { TranslateDirective } from 'app/shared/language';
import { ItemCount } from 'app/shared/pagination';
import { SortByDirective, SortDirective, SortService, type SortState, sortStateSignal } from 'app/shared/sort';
import { ICollectionRun } from '../collection-run.model';
import { CollectionRunDeleteDialog } from '../delete/collection-run-delete-dialog';
import { CollectionRunService } from '../service/collection-run.service';

@Component({
  selector: 'jhi-collection-run',
  templateUrl: './collection-run.html',
  imports: [
    RouterLink,
    FontAwesomeModule,
    AlertError,
    Alert,
    SortDirective,
    SortByDirective,
    TranslateDirective,
    FormatMediumDatetimePipe,
    Filter,
    NgbPagination,
    ItemCount,
  ],
})
export class CollectionRun {
  readonly collectionRuns = signal<ICollectionRun[]>([]);

  sortState = sortStateSignal({});
  filters: IFilterOptions = new FilterOptions();

  readonly itemsPerPage = signal(ITEMS_PER_PAGE);
  readonly totalItems = signal(0);
  readonly page = signal(1);

  readonly router = inject(Router);
  protected readonly collectionRunService = inject(CollectionRunService);
  protected readonly managerClientContext = inject(ManagerClientContextService);

  readonly isLoading = this.collectionRunService.collectionRunsResource.isLoading;

  protected readonly activatedRoute = inject(ActivatedRoute);

  protected readonly activatedRouteState = toSignal(
    combineLatest([this.activatedRoute.queryParamMap, this.activatedRoute.data]).pipe(
      map(([queryParamMap, data]) => ({ queryParamMap, data })),
    ),
    {
      initialValue: {
        queryParamMap: this.activatedRoute.snapshot.queryParamMap,
        data: this.activatedRoute.snapshot.data,
      },
    },
  );

  protected readonly sortService = inject(SortService);
  protected readonly filterOptions = toSignal(this.filters.filterChanges);
  protected modalService = inject(NgbModal);

  constructor() {
    // Не используем параметры, оставшиеся от предыдущего пользователя.
    this.collectionRunService.collectionRunsParams.set(undefined);

    // Инициализируем менеджера и его выбранного клиента.
    this.managerClientContext.initialize().subscribe({
      error: error => {
        console.error('Не удалось загрузить контекст менеджера:', error);
      },
    });

    // Перезагружаем список после инициализации или смены клиента.
    effect(() => {
      const initialized = this.managerClientContext.initialized();

      if (!initialized) {
        return;
      }

      const isManager = this.managerClientContext.isManager();
      const clientUserId = this.managerClientContext.selectedClientUserId();

      if (isManager && clientUserId === null) {
        this.collectionRunService.collectionRunsParams.set(undefined);
        this.collectionRuns.set([]);
        this.totalItems.set(0);
        return;
      }

      untracked(() => {
        this.queryBackend();
      });
    });

    effect(() => {
      const headers = this.collectionRunService.collectionRunsResource.headers();

      if (headers) {
        this.fillComponentAttributesFromResponseHeader(headers);
      }
    });

    effect(() => {
      this.collectionRuns.set(this.fillComponentAttributesFromResponseBody([...this.collectionRunService.collectionRuns()]));
    });

    effect(() => {
      const activatedRouteState = this.activatedRouteState();

      untracked(() => {
        this.fillComponentAttributeFromRoute(activatedRouteState.queryParamMap, activatedRouteState.data);

        this.load();
      });
    });

    effect(() => {
      const filterOptions = this.filterOptions();

      if (filterOptions) {
        untracked(() => {
          this.handleNavigation(1, this.sortState(), filterOptions);
        });
      }
    });
  }

  trackId = (item: ICollectionRun): number => this.collectionRunService.getCollectionRunIdentifier(item);

  delete(collectionRun: ICollectionRun): void {
    const modalRef = this.modalService.open(CollectionRunDeleteDialog, {
      size: 'lg',
      backdrop: 'static',
    });

    modalRef.componentInstance.collectionRun = collectionRun;

    modalRef.closed
      .pipe(
        filter(reason => reason === ITEM_DELETED_EVENT),
        tap(() => this.load()),
      )
      .subscribe();
  }

  load(): void {
    this.queryBackend();
  }

  runCollection(): void {
    this.collectionRunService.runCollection().subscribe({
      next: () => {
        alert('Сбор новостей запущен в фоновом режиме.');

        setTimeout(() => {
          this.load();
        }, 500);
      },

      error(err) {
        console.error(err);
        alert('Ошибка при запуске сбора.');
      },
    });
  }

  navigateToWithComponentValues(event: SortState): void {
    this.handleNavigation(this.page(), event, this.filters.filterOptions);
  }

  navigateToPage(page: number): void {
    this.handleNavigation(page, this.sortState(), this.filters.filterOptions);
  }

  protected fillComponentAttributeFromRoute(params: ParamMap, data: Data): void {
    const page = params.get(PAGE_HEADER);

    this.page.set(+(page ?? 1));

    this.sortState.set(this.sortService.parseSortParam(params.get(SORT) ?? data[DEFAULT_SORT_DATA]));

    this.filters.initializeFromParams(params);
  }

  protected fillComponentAttributesFromResponseBody(data: ICollectionRun[]): ICollectionRun[] {
    return data;
  }

  protected fillComponentAttributesFromResponseHeader(headers: HttpHeaders): void {
    this.totalItems.set(Number(headers.get(TOTAL_COUNT_RESPONSE_HEADER)));
  }

  protected queryBackend(): void {
    // Не отправляем запрос до определения текущего пользователя.
    if (!this.managerClientContext.initialized()) {
      this.collectionRunService.collectionRunsParams.set(undefined);
      return;
    }

    // Менеджер обязан иметь выбранного клиента.
    if (this.managerClientContext.isManager() && this.managerClientContext.selectedClientUserId() === null) {
      this.collectionRunService.collectionRunsParams.set(undefined);
      return;
    }

    const pageToLoad: number = this.page();

    const queryObject: any = {
      page: pageToLoad - 1,
      size: this.itemsPerPage(),
      sort: this.sortService.buildSortParam(this.sortState()),
    };

    for (const filterOption of this.filters.filterOptions) {
      queryObject[filterOption.name] = filterOption.values;
    }

    // Для менеджера автоматически добавляется clientUserId.
    // Для ADMIN и обычного USER параметр не добавляется.
    const params = this.managerClientContext.withClientUserId(queryObject);

    this.collectionRunService.collectionRunsParams.set(params);
  }

  protected handleNavigation(page: number, sortState: SortState, filterOptions?: IFilterOption[]): void {
    const queryParamsObj: any = {
      page,
      size: this.itemsPerPage(),
      sort: this.sortService.buildSortParam(sortState),
    };

    if (filterOptions) {
      for (const filterOption of filterOptions) {
        queryParamsObj[filterOption.nameAsQueryParam()] = filterOption.values;
      }
    }

    this.router.navigate(['./'], {
      relativeTo: this.activatedRoute,
      queryParams: queryParamsObj,
    });
  }
}
