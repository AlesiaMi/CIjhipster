import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { Component, OnInit, inject, signal } from '@angular/core';
import { ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { TranslatePipe } from '@ngx-translate/core';
import { Observable, finalize, map } from 'rxjs';

import { ICompetitor } from 'app/entities/competitor/competitor.model';
import { CompetitorService } from 'app/entities/competitor/service/competitor.service';
import { SourceType } from 'app/entities/enumerations/source-type.model';
import { AlertError } from 'app/shared/alert';
import { TranslateDirective } from 'app/shared/language';
import { IDataSource } from '../data-source.model';
import { DataSourceService } from '../service/data-source.service';
import { ManagerClientContextService } from 'app/core/manager/manager-client-context.service';
import { DataSourceFormGroup, DataSourceFormService } from './data-source-form.service';

@Component({
  selector: 'jhi-data-source-update',
  templateUrl: './data-source-update.html',
  imports: [TranslateDirective, TranslatePipe, FontAwesomeModule, AlertError, ReactiveFormsModule],
})
export class DataSourceUpdate implements OnInit {
  readonly isSaving = signal(false);
  dataSource: IDataSource | null = null;
  sourceTypeValues = Object.keys(SourceType);

  competitorsSharedCollection = signal<ICompetitor[]>([]);

  readonly competitorPage = signal(0);
  readonly competitorHasNext = signal(false);
  readonly competitorLoading = signal(false);
  readonly competitorLoadError = signal(false);

  private readonly competitorPageSize = 50;
  private competitorSearch = '';

  protected dataSourceService = inject(DataSourceService);
  protected dataSourceFormService = inject(DataSourceFormService);
  protected competitorService = inject(CompetitorService);
  protected activatedRoute = inject(ActivatedRoute);
  protected readonly managerClientContext = inject(ManagerClientContextService);
  // eslint-disable-next-line @typescript-eslint/member-ordering
  editForm: DataSourceFormGroup = this.dataSourceFormService.createDataSourceFormGroup();

  compareCompetitor = (o1: ICompetitor | null, o2: ICompetitor | null): boolean => this.competitorService.compareCompetitor(o1, o2);

  ngOnInit(): void {
    this.managerClientContext.initialize().subscribe(() => {
      this.activatedRoute.data.subscribe(({ dataSource }) => {
        this.dataSource = dataSource;

        if (dataSource) {
          this.updateForm(dataSource);
        }

        this.loadRelationshipsOptions();
      });
    });
  }
  previousState(): void {
    globalThis.history.back();
  }

  save(): void {
    this.isSaving.set(true);
    const dataSource = this.dataSourceFormService.getDataSource(this.editForm);
    if (dataSource.id === null) {
      this.subscribeToSaveResponse(this.dataSourceService.create(dataSource));
    } else {
      this.subscribeToSaveResponse(this.dataSourceService.update(dataSource));
    }
  }

  protected subscribeToSaveResponse(result: Observable<IDataSource | null>): void {
    result.pipe(finalize(() => this.onSaveFinalize())).subscribe({
      next: () => this.onSaveSuccess(),
      error: () => this.onSaveError(),
    });
  }

  protected onSaveSuccess(): void {
    this.previousState();
  }

  protected onSaveError(): void {
    // Api for inheritance.
  }

  protected onSaveFinalize(): void {
    this.isSaving.set(false);
  }

  protected updateForm(dataSource: IDataSource): void {
    this.dataSource = dataSource;
    this.dataSourceFormService.resetForm(this.editForm, dataSource);

    this.competitorsSharedCollection.update(competitors =>
      this.competitorService.addCompetitorToCollectionIfMissing<ICompetitor>(competitors, dataSource.competitor),
    );
  }

  protected loadRelationshipsOptions(page = 0, search = this.competitorSearch): void {
    if (page < 0 || this.competitorLoading()) {
      return;
    }

    const term = search.trim();
    this.competitorLoading.set(true);
    this.competitorLoadError.set(false);

    this.competitorService
      .query({
        page,
        size: this.competitorPageSize,
        sort: ['competitorName,asc', 'id,asc'],
        ...(term ? { 'competitorName.contains': term } : {}),
      })
      .pipe(finalize(() => this.competitorLoading.set(false)))
      .subscribe({
        next: response => {
          const rows = response.body ?? [];
          const total = response.headers.get('X-Total-Count');

          // Сохраняем выбранного конкурента, даже если он на другой странице.
          const selected = this.editForm.controls.competitor.value;
          this.competitorsSharedCollection.set(this.competitorService.addCompetitorToCollectionIfMissing(rows, selected));

          this.competitorSearch = term;
          this.competitorPage.set(page);
          this.competitorHasNext.set(
            total === null ? rows.length === this.competitorPageSize : (page + 1) * this.competitorPageSize < Number(total),
          );
        },
        error: () => this.competitorLoadError.set(true),
      });
  }

  protected searchCompetitors(value: string): void {
    this.loadRelationshipsOptions(0, value);
  }
}
